package kindlink;

import com.sun.net.httpserver.HttpExchange;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.*;

/**
 * REST API router and business logic for KindLink.
 * Implements PBKDF2 auth, HMAC-SHA256 HttpOnly cookie sessions, RBAC,
 * item/need/request workflows, private verification docs, reporting, and admin controls.
 */
public final class ApiHandlers {
    private static final String SESSION_COOKIE = "kindlink_session";
    private static final Set<String> VALID_CONDITIONS = Set.of("New", "Like New", "Good", "Usable");
    private static final Set<String> VALID_ORG_TYPES = Set.of(
            "NGO", "Orphanage", "Old Age Home", "Shelter",
            "Community Centre", "Educational Institution", "Other"
    );

    private final Store store;
    private final Security security;
    private final Path imagesDir;
    private final Path docsDir;

    public ApiHandlers(Store store, Security security, Path imagesDir, Path docsDir) {
        this.store = store;
        this.security = security;
        this.imagesDir = imagesDir;
        this.docsDir = docsDir;
    }

    public void handle(HttpExchange ex) throws IOException {
        String method = ex.getRequestMethod().toUpperCase(Locale.ROOT);
        String path = ex.getRequestURI().getPath();
        Map<String, String> query = parseQuery(ex.getRequestURI().getRawQuery());

        // Auth endpoints
        if (method.equals("POST") && path.equals("/api/auth/signup")) { handleSignup(ex); return; }
        if (method.equals("POST") && path.equals("/api/auth/login")) { handleLogin(ex); return; }
        if (method.equals("POST") && path.equals("/api/auth/logout")) { handleLogout(ex); return; }
        if (method.equals("GET") && path.equals("/api/auth/me")) { handleMe(ex); return; }
        if (method.equals("POST") && path.equals("/api/auth/forgot-password")) { handleForgotPassword(ex); return; }
        if (method.equals("POST") && path.equals("/api/auth/reset-password")) { handleResetPassword(ex); return; }

        // Public discovery endpoints
        if (method.equals("GET") && path.equals("/api/home")) { handleHome(ex); return; }
        if (method.equals("GET") && path.equals("/api/categories")) { handleCategories(ex); return; }
        if (method.equals("GET") && path.equals("/api/items")) { handleListItems(ex, query); return; }
        if (method.equals("GET") && path.startsWith("/api/items/")) {
            String id = path.substring("/api/items/".length());
            if (!id.contains("/")) { handleGetItem(ex, id); return; }
        }
        if (method.equals("GET") && path.equals("/api/organizations")) { handleListOrgs(ex, query); return; }
        if (method.equals("GET") && path.startsWith("/api/organizations/")) {
            String id = path.substring("/api/organizations/".length());
            if (!id.contains("/")) { handleGetOrg(ex, id); return; }
        }
        if (method.equals("GET") && path.equals("/api/needs")) { handleListNeeds(ex, query); return; }

        // Authenticated endpoints below
        Map<String, Object> user = currentUser(ex);
        if (user == null) {
            Main.sendJson(ex, 401, Json.obj("error", "Authentication required. Please sign in."));
            return;
        }
        if ("suspended".equalsIgnoreCase(Json.str(user, "status"))) {
            clearCookie(ex);
            Main.sendJson(ex, 403, Json.obj("error", "This account has been suspended by an administrator."));
            return;
        }

        // Uploads & protected docs
        if (method.equals("POST") && path.equals("/api/uploads/image")) { handleUploadImage(ex); return; }
        if (method.equals("POST") && path.equals("/api/uploads/doc")) { handleUploadDoc(ex, user); return; }
        if (method.equals("GET") && path.startsWith("/api/docs/")) {
            handleDownloadDoc(ex, user, path.substring("/api/docs/".length()));
            return;
        }

        // Notifications & Reports
        if (method.equals("GET") && path.equals("/api/notifications")) { handleGetNotifications(ex, user); return; }
        if (method.equals("POST") && path.equals("/api/notifications/read")) { handleReadNotifications(ex, user); return; }
        if (method.equals("POST") && path.equals("/api/reports")) { handleCreateReport(ex, user); return; }

        // Donor Portal
        if (method.equals("GET") && path.equals("/api/donor/dashboard")) { handleDonorDashboard(ex, user); return; }
        if (method.equals("POST") && path.equals("/api/donor/items")) { handleCreateItem(ex, user); return; }
        if (method.equals("PUT") && path.startsWith("/api/donor/items/")) {
            handleUpdateItem(ex, user, path.substring("/api/donor/items/".length()));
            return;
        }
        if (method.equals("DELETE") && path.startsWith("/api/donor/items/")) {
            handleDeleteItem(ex, user, path.substring("/api/donor/items/".length()));
            return;
        }

        // Organization Portal
        if (method.equals("GET") && path.equals("/api/org/dashboard")) { handleOrgDashboard(ex, user); return; }
        if (method.equals("PUT") && path.equals("/api/org/profile")) { handleUpdateOrgProfile(ex, user); return; }
        if (method.equals("POST") && path.equals("/api/org/needs")) { handleCreateNeed(ex, user); return; }
        if (method.equals("PUT") && path.startsWith("/api/org/needs/")) {
            handleUpdateNeed(ex, user, path.substring("/api/org/needs/".length()));
            return;
        }
        if (method.equals("DELETE") && path.startsWith("/api/org/needs/")) {
            handleDeleteNeed(ex, user, path.substring("/api/org/needs/".length()));
            return;
        }

        // Request Workflow
        if (method.equals("POST") && path.startsWith("/api/items/") && path.endsWith("/request")) {
            String itemId = path.substring("/api/items/".length(), path.length() - "/request".length());
            handleCreateRequest(ex, user, itemId);
            return;
        }
        if (path.startsWith("/api/requests/")) {
            String rest = path.substring("/api/requests/".length());
            String[] parts = rest.split("/");
            if (parts.length == 2 && method.equals("POST")) {
                String reqId = parts[0];
                String action = parts[1];
                switch (action) {
                    case "accept" -> { handleAcceptRequest(ex, user, reqId); return; }
                    case "decline" -> { handleDeclineRequest(ex, user, reqId); return; }
                    case "schedule" -> { handleScheduleRequest(ex, user, reqId); return; }
                    case "handed-over" -> { handleDonorHandedOver(ex, user, reqId); return; }
                    case "confirm-receipt" -> { handleOrgConfirmReceipt(ex, user, reqId); return; }
                    case "cancel" -> { handleCancelRequest(ex, user, reqId); return; }
                    case "message" -> { handleRequestMessage(ex, user, reqId); return; }
                    default -> {}
                }
            }
        }

        // Admin Panel
        if (path.startsWith("/api/admin/")) {
            if (!"ADMIN".equalsIgnoreCase(Json.str(user, "role"))) {
                Main.sendJson(ex, 403, Json.obj("error", "Administrator privileges required."));
                return;
            }
            if (method.equals("GET") && path.equals("/api/admin/overview")) { handleAdminOverview(ex); return; }
            if (method.equals("POST") && path.startsWith("/api/admin/organizations/") && path.endsWith("/review")) {
                String orgId = path.substring("/api/admin/organizations/".length(), path.length() - "/review".length());
                handleAdminReviewOrg(ex, orgId);
                return;
            }
            if (method.equals("POST") && path.startsWith("/api/admin/users/") && path.endsWith("/status")) {
                String uid = path.substring("/api/admin/users/".length(), path.length() - "/status".length());
                handleAdminUserStatus(ex, user, uid);
                return;
            }
            if (method.equals("POST") && path.startsWith("/api/admin/items/") && path.endsWith("/moderate")) {
                String itemId = path.substring("/api/admin/items/".length(), path.length() - "/moderate".length());
                handleAdminModerateItem(ex, itemId);
                return;
            }
            if (method.equals("POST") && path.startsWith("/api/admin/reports/") && path.endsWith("/resolve")) {
                String repId = path.substring("/api/admin/reports/".length(), path.length() - "/resolve".length());
                handleAdminResolveReport(ex, repId);
                return;
            }
            if (method.equals("POST") && path.equals("/api/admin/categories")) { handleAdminAddCategory(ex); return; }
            if (method.equals("DELETE") && path.startsWith("/api/admin/categories/")) {
                handleAdminDeleteCategory(ex, path.substring("/api/admin/categories/".length()));
                return;
            }
        }

        Main.sendJson(ex, 404, Json.obj("error", "API endpoint not found"));
    }

    // ---------- Auth Handlers ----------

    private void handleSignup(HttpExchange ex) throws IOException {
        Map<String, Object> body = readJsonBody(ex);
        if (body == null) return;

        String fullName = Json.str(body, "fullName").trim();
        String email = Json.str(body, "email").trim().toLowerCase(Locale.ROOT);
        String password = Json.str(body, "password");
        String confirmPassword = Json.str(body, "confirmPassword");
        String accountType = Json.str(body, "accountType").trim().toUpperCase(Locale.ROOT);

        if (fullName.length() < 2) {
            Main.sendJson(ex, 400, Json.obj("error", "Please enter your full name."));
            return;
        }
        if (!email.contains("@") || !email.contains(".")) {
            Main.sendJson(ex, 400, Json.obj("error", "Please enter a valid email address."));
            return;
        }
        if (password.length() < 8) {
            Main.sendJson(ex, 400, Json.obj("error", "Password must be at least 8 characters."));
            return;
        }
        if (!password.equals(confirmPassword)) {
            Main.sendJson(ex, 400, Json.obj("error", "Password and Confirm Password do not match."));
            return;
        }
        if (!accountType.equals("DONOR") && !accountType.equals("ORGANIZATION")) {
            Main.sendJson(ex, 400, Json.obj("error", "Account type must be Donor or Organization."));
            return;
        }

        // Organization fields validation
        String orgName = Json.str(body, "orgName").trim();
        String orgType = Json.str(body, "orgType").trim();
        String city = Json.str(body, "city").trim();
        String address = Json.str(body, "address").trim();
        String contactPhone = Json.str(body, "contactPhone").trim();
        String orgDesc = Json.str(body, "orgDescription").trim();
        String docName = Json.str(body, "docName").trim();
        String docDataUrl = Json.str(body, "docDataUrl").trim();

        if (accountType.equals("ORGANIZATION")) {
            if (orgName.length() < 2 || city.isEmpty() || address.isEmpty() || contactPhone.isEmpty() || orgDesc.length() < 10) {
                Main.sendJson(ex, 400, Json.obj("error", "Organizations must provide organization name, city, address, contact details, and a description (10+ characters)."));
                return;
            }
            if (!VALID_ORG_TYPES.contains(orgType)) {
                orgType = "NGO";
            }
        }

        String savedDocId = null;
        Map<String, Object> savedDocMeta = null;
        if (accountType.equals("ORGANIZATION") && !docDataUrl.isEmpty()) {
            savedDocMeta = saveDocFromDataUrl(docName.isEmpty() ? "registration-proof" : docName, docDataUrl);
            if (savedDocMeta == null) {
                Main.sendJson(ex, 400, Json.obj("error", "Invalid verification document format. Upload PDF, PNG, or JPG (max 6 MB)."));
                return;
            }
            savedDocId = Json.str(savedDocMeta, "id");
        }

        final String finalOrgType = orgType;
        final Map<String, Object> finalDocMeta = savedDocMeta;
        final String finalDocId = savedDocId;

        Map<String, Object> created = store.write(v -> {
            if (v.findUserByEmail(email) != null) {
                return Json.obj("_error", "An account with this email already exists.");
            }
            String now = Instant.now().toString();
            String userId = security.newId("usr");
            String orgId = "";

            if (accountType.equals("ORGANIZATION")) {
                orgId = security.newId("org");
                List<Object> docs = new ArrayList<>();
                if (finalDocMeta != null) {
                    finalDocMeta.put("orgId", orgId);
                    docs.add(finalDocMeta);
                }
                v.organizations().add(Json.obj(
                        "id", orgId,
                        "ownerUserId", userId,
                        "name", orgName,
                        "type", finalOrgType,
                        "city", city,
                        "address", address,
                        "contactPhone", contactPhone,
                        "contactEmail", email,
                        "description", orgDesc,
                        "imageUrl", defaultOrgImage(finalOrgType),
                        "verificationStatus", "Pending",
                        "verificationNote", "Submitted for administrator verification review.",
                        "docIds", docs,
                        "isDemo", false,
                        "createdAt", now
                ));
                // Notify admins
                for (Map<String, Object> u : v.users()) {
                    if ("ADMIN".equalsIgnoreCase(Json.str(u, "role"))) {
                        v.notifyUser(Json.str(u, "id"),
                                "New organization application",
                                orgName + " (" + finalOrgType + ", " + city + ") applied for verification.",
                                "admin");
                    }
                }
            }

            Map<String, Object> newUser = Json.obj(
                    "id", userId,
                    "fullName", fullName,
                    "email", email,
                    "passwordHash", security.hashPassword(password),
                    "role", accountType,
                    "status", "active",
                    "orgId", orgId,
                    "isDemo", false,
                    "createdAt", now
            );
            v.users().add(newUser);
            v.notifyUser(userId,
                    "Welcome to KindLink",
                    accountType.equals("ORGANIZATION")
                            ? "Your organization profile is registered and awaiting verification."
                            : "Your donor account is ready. List unused essentials whenever you're ready.",
                    accountType.equals("ORGANIZATION") ? "org-portal" : "donor-portal");

            return buildSafeUserPayload(v, newUser);
        });

        if (created.containsKey("_error")) {
            if (finalDocId != null) {
                deleteStoredDocSilently(finalDocId);
            }
            Main.sendJson(ex, 409, Json.obj("error", created.get("_error")));
            return;
        }

        String token = security.createSessionToken(Json.str(created, "id"), Json.str(created, "role"));
        setSessionCookie(ex, token);
        Main.sendJson(ex, 201, Json.obj("user", created));
    }

    private void handleLogin(HttpExchange ex) throws IOException {
        Map<String, Object> body = readJsonBody(ex);
        if (body == null) return;
        String email = Json.str(body, "email").trim().toLowerCase(Locale.ROOT);
        String password = Json.str(body, "password");

        if (email.isEmpty() || password.isEmpty()) {
            Main.sendJson(ex, 400, Json.obj("error", "Email and password are required."));
            return;
        }

        Map<String, Object> res = store.read(v -> {
            Map<String, Object> u = v.findUserByEmail(email);
            if (u == null || !security.verifyPassword(password, Json.str(u, "passwordHash"))) {
                return Json.obj("_status", 401, "_error", "Invalid email or password.");
            }
            if ("suspended".equalsIgnoreCase(Json.str(u, "status"))) {
                return Json.obj("_status", 403, "_error", "Your account has been suspended by an administrator.");
            }
            return buildSafeUserPayload(v, u);
        });

        if (res.containsKey("_error")) {
            Main.sendJson(ex, Json.numInt(res, "_status", 401), Json.obj("error", res.get("_error")));
            return;
        }

        String token = security.createSessionToken(Json.str(res, "id"), Json.str(res, "role"));
        setSessionCookie(ex, token);
        Main.sendJson(ex, 200, Json.obj("user", res));
    }

    private void handleLogout(HttpExchange ex) throws IOException {
        clearCookie(ex);
        Main.sendJson(ex, 200, Json.obj("ok", true));
    }

    private void handleMe(HttpExchange ex) throws IOException {
        Map<String, Object> user = currentUser(ex);
        if (user == null) {
            Main.sendJson(ex, 200, Json.obj("user", null));
            return;
        }
        Map<String, Object> payload = store.read(v -> buildSafeUserPayload(v, user));
        Main.sendJson(ex, 200, Json.obj("user", payload));
    }

    private void handleForgotPassword(HttpExchange ex) throws IOException {
        Map<String, Object> body = readJsonBody(ex);
        if (body == null) return;
        String email = Json.str(body, "email").trim().toLowerCase(Locale.ROOT);
        if (email.isEmpty()) {
            Main.sendJson(ex, 400, Json.obj("error", "Please provide your account email."));
            return;
        }

        String resetCode = security.newResetCode();
        String codeHash = security.sha256Hex(resetCode);

        boolean found = store.write(v -> {
            Map<String, Object> u = v.findUserByEmail(email);
            if (u == null) return false;
            v.resetTokens().removeIf(t -> email.equalsIgnoreCase(Json.str(t, "email")));
            v.resetTokens().add(Json.obj(
                    "tokenHash", codeHash,
                    "email", email,
                    "userId", Json.str(u, "id"),
                    "expiresAt", Instant.now().plusSeconds(900).toString()
            ));
            return true;
        });

        // Because this local server has no external SMTP configured, return a clear local reset code preview when found.
        if (found) {
            Main.sendJson(ex, 200, Json.obj(
                    "ok", true,
                    "message", "Reset code generated (valid 15 minutes). Since local SMTP is not configured, use this verification code below.",
                    "localResetCode", resetCode
            ));
        } else {
            Main.sendJson(ex, 200, Json.obj(
                    "ok", true,
                    "message", "If an account exists for that email, a password reset code has been generated."
            ));
        }
    }

    private void handleResetPassword(HttpExchange ex) throws IOException {
        Map<String, Object> body = readJsonBody(ex);
        if (body == null) return;
        String email = Json.str(body, "email").trim().toLowerCase(Locale.ROOT);
        String code = Json.str(body, "resetCode").trim();
        String newPass = Json.str(body, "newPassword");
        String confirm = Json.str(body, "confirmPassword");

        if (email.isEmpty() || code.isEmpty() || newPass.length() < 8) {
            Main.sendJson(ex, 400, Json.obj("error", "Email, reset code, and a new password (8+ chars) are required."));
            return;
        }
        if (!newPass.equals(confirm)) {
            Main.sendJson(ex, 400, Json.obj("error", "Passwords do not match."));
            return;
        }

        String codeHash = security.sha256Hex(code);
        String err = store.write(v -> {
            Map<String, Object> matched = null;
            for (Map<String, Object> t : v.resetTokens()) {
                if (email.equalsIgnoreCase(Json.str(t, "email")) && codeHash.equals(Json.str(t, "tokenHash"))) {
                    matched = t;
                    break;
                }
            }
            if (matched == null) return "Invalid or expired reset code.";
            Instant exp = Instant.parse(Json.str(matched, "expiresAt"));
            if (Instant.now().isAfter(exp)) {
                v.resetTokens().remove(matched);
                return "Reset code has expired. Please request a new one.";
            }
            Map<String, Object> u = v.findUserByEmail(email);
            if (u == null) return "Account not found.";
            u.put("passwordHash", security.hashPassword(newPass));
            v.resetTokens().remove(matched);
            return "";
        });

        if (!err.isEmpty()) {
            Main.sendJson(ex, 400, Json.obj("error", err));
            return;
        }
        Main.sendJson(ex, 200, Json.obj("ok", true, "message", "Password updated. You can now sign in."));
    }

    // ---------- Public Discovery ----------

    private void handleHome(HttpExchange ex) throws IOException {
        Map<String, Object> data = store.read(v -> {
            List<Map<String, Object>> cats = new ArrayList<>(v.categories());
            cats.sort(Comparator.comparingInt(c -> Json.numInt(c, "order", 99)));

            // Featured orgs: verified real orgs first, then demo showcase orgs
            List<Map<String, Object>> featured = new ArrayList<>();
            for (Map<String, Object> o : v.organizations()) {
                if (!Json.bool(o, "isDemo", false) && "Verified".equalsIgnoreCase(Json.str(o, "verificationStatus"))) {
                    featured.add(publicOrgView(v, o));
                }
            }
            for (Map<String, Object> o : v.organizations()) {
                if (Json.bool(o, "isDemo", false)) {
                    featured.add(publicOrgView(v, o));
                }
            }
            if (featured.size() > 6) featured = featured.subList(0, 6);

            return Json.obj(
                    "impact", v.realImpactStats(),
                    "categories", cats,
                    "featuredOrganizations", featured
            );
        });
        Main.sendJson(ex, 200, data);
    }

    private void handleCategories(HttpExchange ex) throws IOException {
        List<Map<String, Object>> cats = store.read(v -> {
            List<Map<String, Object>> copy = new ArrayList<>(v.categories());
            copy.sort(Comparator.comparingInt(c -> Json.numInt(c, "order", 99)));
            return copy;
        });
        Main.sendJson(ex, 200, Json.obj("categories", cats));
    }

    private void handleListItems(HttpExchange ex, Map<String, String> q) throws IOException {
        String search = q.getOrDefault("q", "").trim().toLowerCase(Locale.ROOT);
        String category = q.getOrDefault("category", "").trim();
        String location = q.getOrDefault("location", "").trim().toLowerCase(Locale.ROOT);
        String condition = q.getOrDefault("condition", "").trim();
        String availability = q.getOrDefault("availability", "").trim().toLowerCase(Locale.ROOT);
        String sort = q.getOrDefault("sort", "newest").trim();
        boolean includeDemo = !"false".equalsIgnoreCase(q.getOrDefault("includeDemo", "true"));

        List<Map<String, Object>> results = store.read(v -> {
            List<Map<String, Object>> out = new ArrayList<>();
            for (Map<String, Object> it : v.items()) {
                String st = Json.str(it, "status");
                if ("Removed".equalsIgnoreCase(st) || "Completed".equalsIgnoreCase(st)) continue;
                boolean isDemo = Json.bool(it, "isDemo", false);
                if (!includeDemo && isDemo) continue;
                if (!category.isEmpty() && !category.equalsIgnoreCase("All") && !category.equalsIgnoreCase(Json.str(it, "category"))) continue;
                if (!condition.isEmpty() && !condition.equalsIgnoreCase("All") && !condition.equalsIgnoreCase(Json.str(it, "condition"))) continue;
                if (!location.isEmpty() && !Json.str(it, "location").toLowerCase(Locale.ROOT).contains(location)) continue;
                if (!availability.isEmpty() && !Json.str(it, "availability").toLowerCase(Locale.ROOT).contains(availability)) continue;
                if (!search.isEmpty()) {
                    String hay = (Json.str(it, "name") + " " + Json.str(it, "description") + " "
                            + Json.str(it, "category") + " " + Json.str(it, "location")).toLowerCase(Locale.ROOT);
                    if (!hay.contains(search)) continue;
                }
                out.add(publicItemView(it));
            }

            switch (sort) {
                case "qty_desc" -> out.sort((a, b) -> Integer.compare(Json.numInt(b, "quantity", 1), Json.numInt(a, "quantity", 1)));
                case "oldest" -> out.sort(Comparator.comparing(a -> Json.str(a, "createdAt")));
                default -> out.sort((a, b) -> {
                    int demoCmp = Boolean.compare(Json.bool(a, "isDemo", false), Json.bool(b, "isDemo", false));
                    if (demoCmp != 0) return demoCmp;
                    return Json.str(b, "createdAt").compareTo(Json.str(a, "createdAt"));
                });
            }
            return out;
        });

        Main.sendJson(ex, 200, Json.obj("items", results));
    }

    private void handleGetItem(HttpExchange ex, String itemId) throws IOException {
        Map<String, Object> item = store.read(v -> {
            Map<String, Object> it = v.findById("items", itemId);
            if (it == null || "Removed".equalsIgnoreCase(Json.str(it, "status"))) return null;
            return publicItemView(it);
        });
        if (item == null) {
            Main.sendJson(ex, 404, Json.obj("error", "Donation listing not found."));
            return;
        }
        Main.sendJson(ex, 200, Json.obj("item", item));
    }

    private void handleListOrgs(HttpExchange ex, Map<String, String> q) throws IOException {
        String type = q.getOrDefault("type", "").trim();
        String location = q.getOrDefault("location", "").trim().toLowerCase(Locale.ROOT);
        String verifiedOnly = q.getOrDefault("verifiedOnly", "").trim();
        boolean includeDemo = !"false".equalsIgnoreCase(q.getOrDefault("includeDemo", "true"));

        List<Map<String, Object>> orgs = store.read(v -> {
            List<Map<String, Object>> out = new ArrayList<>();
            for (Map<String, Object> o : v.organizations()) {
                if (!includeDemo && Json.bool(o, "isDemo", false)) continue;
                if (!type.isEmpty() && !type.equalsIgnoreCase("All") && !type.equalsIgnoreCase(Json.str(o, "type"))) continue;
                if (!location.isEmpty() && !Json.str(o, "city").toLowerCase(Locale.ROOT).contains(location)
                        && !Json.str(o, "address").toLowerCase(Locale.ROOT).contains(location)) continue;
                if ("true".equalsIgnoreCase(verifiedOnly) && !"Verified".equalsIgnoreCase(Json.str(o, "verificationStatus"))) continue;
                out.add(publicOrgView(v, o));
            }
            out.sort((a, b) -> {
                int demoCmp = Boolean.compare(Json.bool(a, "isDemo", false), Json.bool(b, "isDemo", false));
                if (demoCmp != 0) return demoCmp;
                boolean va = "Verified".equalsIgnoreCase(Json.str(a, "verificationStatus"));
                boolean vb = "Verified".equalsIgnoreCase(Json.str(b, "verificationStatus"));
                return Boolean.compare(vb, va);
            });
            return out;
        });
        Main.sendJson(ex, 200, Json.obj("organizations", orgs));
    }

    private void handleGetOrg(HttpExchange ex, String orgId) throws IOException {
        Map<String, Object> res = store.read(v -> {
            Map<String, Object> o = v.findById("organizations", orgId);
            if (o == null) return null;
            return publicOrgView(v, o);
        });
        if (res == null) {
            Main.sendJson(ex, 404, Json.obj("error", "Organization not found."));
            return;
        }
        Main.sendJson(ex, 200, Json.obj("organization", res));
    }

    private void handleListNeeds(HttpExchange ex, Map<String, String> q) throws IOException {
        String search = q.getOrDefault("q", "").trim().toLowerCase(Locale.ROOT);
        String category = q.getOrDefault("category", "").trim();
        String priority = q.getOrDefault("priority", "").trim();
        String orgId = q.getOrDefault("orgId", "").trim();

        List<Map<String, Object>> needs = store.read(v -> {
            List<Map<String, Object>> out = new ArrayList<>();
            for (Map<String, Object> n : v.needs()) {
                if (!"Open".equalsIgnoreCase(Json.str(n, "status"))) continue;
                if (!orgId.isEmpty() && !orgId.equals(Json.str(n, "orgId"))) continue;
                if (!category.isEmpty() && !category.equalsIgnoreCase("All") && !category.equalsIgnoreCase(Json.str(n, "category"))) continue;
                if (!priority.isEmpty() && !priority.equalsIgnoreCase("All") && !priority.equalsIgnoreCase(Json.str(n, "priority"))) continue;
                if (!search.isEmpty()) {
                    String hay = (Json.str(n, "itemNeeded") + " " + Json.str(n, "orgName") + " "
                            + Json.str(n, "location") + " " + Json.str(n, "description")).toLowerCase(Locale.ROOT);
                    if (!hay.contains(search)) continue;
                }
                Map<String, Object> copy = new LinkedHashMap<>(n);
                Map<String, Object> org = v.findById("organizations", Json.str(n, "orgId"));
                if (org != null) {
                    copy.put("orgVerificationStatus", Json.str(org, "verificationStatus"));
                    copy.put("orgType", Json.str(org, "type"));
                }
                out.add(copy);
            }
            out.sort((a, b) -> Boolean.compare(Json.bool(a, "isDemo", false), Json.bool(b, "isDemo", false)));
            return out;
        });
        Main.sendJson(ex, 200, Json.obj("needs", needs));
    }

    // ---------- Uploads & Protected Documents ----------

    private void handleUploadImage(HttpExchange ex) throws IOException {
        Map<String, Object> body = readJsonBody(ex);
        if (body == null) return;
        String dataUrl = Json.str(body, "dataUrl");
        if (dataUrl.isEmpty()) {
            Main.sendJson(ex, 400, Json.obj("error", "Missing image payload."));
            return;
        }
        String ext;
        if (dataUrl.startsWith("data:image/png;base64,")) ext = ".png";
        else if (dataUrl.startsWith("data:image/jpeg;base64,") || dataUrl.startsWith("data:image/jpg;base64,")) ext = ".jpg";
        else if (dataUrl.startsWith("data:image/webp;base64,")) ext = ".webp";
        else {
            Main.sendJson(ex, 400, Json.obj("error", "Only PNG, JPG, and WEBP images are supported."));
            return;
        }
        int comma = dataUrl.indexOf(',');
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(dataUrl.substring(comma + 1));
        } catch (IllegalArgumentException e) {
            Main.sendJson(ex, 400, Json.obj("error", "Invalid base64 image data."));
            return;
        }
        if (bytes.length > 4 * 1024 * 1024) {
            Main.sendJson(ex, 400, Json.obj("error", "Image exceeds 4 MB limit."));
            return;
        }
        String fileName = security.newId("img") + ext;
        Path target = imagesDir.resolve(fileName).normalize();
        Files.write(target, bytes);
        Main.sendJson(ex, 201, Json.obj("url", "/uploads/images/" + fileName));
    }

    private void handleUploadDoc(HttpExchange ex, Map<String, Object> user) throws IOException {
        if (!"ORGANIZATION".equalsIgnoreCase(Json.str(user, "role")) && !"ADMIN".equalsIgnoreCase(Json.str(user, "role"))) {
            Main.sendJson(ex, 403, Json.obj("error", "Only organizations can upload verification documents."));
            return;
        }
        Map<String, Object> body = readJsonBody(ex);
        if (body == null) return;
        String fileName = Json.str(body, "fileName").trim();
        String dataUrl = Json.str(body, "dataUrl").trim();
        Map<String, Object> meta = saveDocFromDataUrl(fileName.isEmpty() ? "verification-doc" : fileName, dataUrl);
        if (meta == null) {
            Main.sendJson(ex, 400, Json.obj("error", "Invalid document. Upload PDF, PNG, or JPG (max 6 MB)."));
            return;
        }
        String orgId = Json.str(user, "orgId");
        meta.put("orgId", orgId);

        store.write(v -> {
            Map<String, Object> org = v.findById("organizations", orgId);
            if (org != null) {
                List<Object> docs = Json.list(org, "docIds");
                docs.add(meta);
                org.put("docIds", docs);
                if ("Rejected".equalsIgnoreCase(Json.str(org, "verificationStatus"))) {
                    org.put("verificationStatus", "Pending");
                    org.put("verificationNote", "Updated verification document submitted for review.");
                }
            }
            return null;
        });

        Main.sendJson(ex, 201, Json.obj("document", meta));
    }

    private void handleDownloadDoc(HttpExchange ex, Map<String, Object> user, String docId) throws IOException {
        String safeId = Security.sanitizeFilename(docId);
        Map<String, Object> found = store.read(v -> {
            for (Map<String, Object> o : v.organizations()) {
                for (Object dObj : Json.list(o, "docIds")) {
                    if (dObj instanceof Map<?, ?> raw) {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> d = (Map<String, Object>) raw;
                        if (safeId.equals(Json.str(d, "id"))) {
                            return Json.obj("org", o, "doc", d);
                        }
                    }
                }
            }
            return null;
        });
        if (found == null) {
            Main.sendJson(ex, 404, Json.obj("error", "Verification document not found."));
            return;
        }
        Map<String, Object> org = Json.map(found, "org");
        Map<String, Object> doc = Json.map(found, "doc");
        boolean isAdmin = "ADMIN".equalsIgnoreCase(Json.str(user, "role"));
        boolean isOwner = Json.str(user, "id").equals(Json.str(org, "ownerUserId"));
        if (!isAdmin && !isOwner) {
            Main.sendJson(ex, 403, Json.obj("error", "Access denied. Verification documents are private."));
            return;
        }
        String storedFile = Security.sanitizeFilename(Json.str(doc, "storedName"));
        Path p = docsDir.resolve(storedFile).normalize();
        if (!p.startsWith(docsDir) || !Files.isRegularFile(p)) {
            Main.sendJson(ex, 404, Json.obj("error", "Document file missing on disk."));
            return;
        }
        byte[] bytes = Files.readAllBytes(p);
        String ct = Json.str(doc, "contentType");
        if (ct.isEmpty()) ct = "application/octet-stream";
        ex.getResponseHeaders().set("Content-Type", ct);
        ex.getResponseHeaders().set("Content-Disposition", "inline; filename=\"" + Security.sanitizeFilename(Json.str(doc, "originalName")) + "\"");
        ex.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        ex.sendResponseHeaders(200, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }

    // ---------- Notifications & Reports ----------

    private void handleGetNotifications(HttpExchange ex, Map<String, Object> user) throws IOException {
        String uid = Json.str(user, "id");
        List<Map<String, Object>> list = store.read(v -> {
            List<Map<String, Object>> out = new ArrayList<>();
            for (Map<String, Object> n : v.notifications()) {
                if (uid.equals(Json.str(n, "userId"))) out.add(n);
            }
            return out;
        });
        Main.sendJson(ex, 200, Json.obj("notifications", list));
    }

    private void handleReadNotifications(HttpExchange ex, Map<String, Object> user) throws IOException {
        String uid = Json.str(user, "id");
        store.write(v -> {
            for (Map<String, Object> n : v.notifications()) {
                if (uid.equals(Json.str(n, "userId"))) n.put("read", true);
            }
            return null;
        });
        Main.sendJson(ex, 200, Json.obj("ok", true));
    }

    private void handleCreateReport(HttpExchange ex, Map<String, Object> user) throws IOException {
        Map<String, Object> body = readJsonBody(ex);
        if (body == null) return;
        String targetType = Json.str(body, "targetType").trim().toLowerCase(Locale.ROOT);
        String targetId = Json.str(body, "targetId").trim();
        String reason = Json.str(body, "reason").trim();
        String details = Json.str(body, "details").trim();

        if (!targetType.equals("item") && !targetType.equals("organization")) {
            Main.sendJson(ex, 400, Json.obj("error", "Report target must be an item or organization."));
            return;
        }
        if (reason.isEmpty() || targetId.isEmpty()) {
            Main.sendJson(ex, 400, Json.obj("error", "Please select a reason for reporting."));
            return;
        }

        String err = store.write(v -> {
            Map<String, Object> target = targetType.equals("item")
                    ? v.findById("items", targetId)
                    : v.findById("organizations", targetId);
            if (target == null) return "Reported record was not found.";
            String label = Json.str(target, "name");

            v.reports().add(0, Json.obj(
                    "id", security.newId("rep"),
                    "reporterUserId", Json.str(user, "id"),
                    "reporterName", Json.str(user, "fullName"),
                    "targetType", targetType,
                    "targetId", targetId,
                    "targetLabel", label,
                    "reason", reason,
                    "details", details,
                    "status", "Open",
                    "adminNote", "",
                    "createdAt", Instant.now().toString()
            ));
            for (Map<String, Object> u : v.users()) {
                if ("ADMIN".equalsIgnoreCase(Json.str(u, "role"))) {
                    v.notifyUser(Json.str(u, "id"),
                            "Safety report submitted",
                            "Report against " + targetType + " \"" + label + "\": " + reason,
                            "admin");
                }
            }
            return "";
        });

        if (!err.isEmpty()) {
            Main.sendJson(ex, 404, Json.obj("error", err));
            return;
        }
        Main.sendJson(ex, 201, Json.obj("ok", true, "message", "Thank you. Our trust & safety team has received your report."));
    }

    // ---------- Donor Portal ----------

    private void handleDonorDashboard(HttpExchange ex, Map<String, Object> user) throws IOException {
        String role = Json.str(user, "role");
        if (!"DONOR".equalsIgnoreCase(role) && !"ADMIN".equalsIgnoreCase(role)) {
            Main.sendJson(ex, 403, Json.obj("error", "Donor account required."));
            return;
        }
        String uid = Json.str(user, "id");
        Map<String, Object> dash = store.read(v -> {
            List<Map<String, Object>> myItems = new ArrayList<>();
            for (Map<String, Object> it : v.items()) {
                if (uid.equals(Json.str(it, "donorUserId")) && !"Removed".equalsIgnoreCase(Json.str(it, "status"))) {
                    myItems.add(it);
                }
            }
            List<Map<String, Object>> incomingRequests = new ArrayList<>();
            for (Map<String, Object> r : v.requests()) {
                if (uid.equals(Json.str(r, "donorUserId"))) {
                    incomingRequests.add(enrichRequestForParty(v, r));
                }
            }
            long activeCount = myItems.stream().filter(i -> !"Completed".equalsIgnoreCase(Json.str(i, "status"))).count();
            long pendingReqCount = incomingRequests.stream().filter(r -> "Pending".equalsIgnoreCase(Json.str(r, "status"))).count();
            long completedCount = incomingRequests.stream().filter(r -> "Completed".equalsIgnoreCase(Json.str(r, "status"))).count();

            return Json.obj(
                    "items", myItems,
                    "requests", incomingRequests,
                    "summary", Json.obj(
                            "activeListings", activeCount,
                            "pendingRequests", pendingReqCount,
                            "completedHandoffs", completedCount
                    )
            );
        });
        Main.sendJson(ex, 200, dash);
    }

    private void handleCreateItem(HttpExchange ex, Map<String, Object> user) throws IOException {
        String role = Json.str(user, "role");
        if (!"DONOR".equalsIgnoreCase(role) && !"ADMIN".equalsIgnoreCase(role)) {
            Main.sendJson(ex, 403, Json.obj("error", "Only donor accounts can list donation items."));
            return;
        }
        Map<String, Object> body = readJsonBody(ex);
        if (body == null) return;

        String name = Json.str(body, "name").trim();
        String category = Json.str(body, "category").trim();
        int quantity = Math.max(1, Json.numInt(body, "quantity", 1));
        String condition = Json.str(body, "condition").trim();
        String description = Json.str(body, "description").trim();
        String location = Json.str(body, "location").trim();
        String availability = Json.str(body, "availability").trim();
        String handoverMethod = Json.str(body, "handoverMethod").trim();
        List<Object> rawPhotos = Json.list(body, "photos");

        if (name.length() < 2 || category.isEmpty() || location.isEmpty() || description.length() < 5) {
            Main.sendJson(ex, 400, Json.obj("error", "Item name, category, location, and description are required."));
            return;
        }
        final String finalCondition = VALID_CONDITIONS.contains(condition) ? condition : "Good";
        final String finalAvailability = availability.isEmpty() ? "Flexible with prior notice" : availability;
        final String finalHandover = handoverMethod.isEmpty() ? "Public Community Spot" : handoverMethod;

        List<String> photos = sanitizePhotoUrls(rawPhotos, category);
        String now = Instant.now().toString();
        String itemId = security.newId("itm");

        Map<String, Object> created = store.write(v -> {
            Map<String, Object> item = Json.obj(
                    "id", itemId,
                    "donorUserId", Json.str(user, "id"),
                    "donorName", Json.str(user, "fullName"),
                    "name", name,
                    "category", category,
                    "quantity", quantity,
                    "condition", finalCondition,
                    "description", description,
                    "location", location,
                    "availability", finalAvailability,
                    "handoverMethod", finalHandover,
                    "photos", photos,
                    "status", "Available",
                    "isDemo", false,
                    "createdAt", now,
                    "updatedAt", now
            );
            v.items().add(0, item);
            return item;
        });

        Main.sendJson(ex, 201, Json.obj("item", created));
    }

    private void handleUpdateItem(HttpExchange ex, Map<String, Object> user, String itemId) throws IOException {
        Map<String, Object> body = readJsonBody(ex);
        if (body == null) return;

        Map<String, Object> result = store.write(v -> {
            Map<String, Object> it = v.findById("items", itemId);
            if (it == null || "Removed".equalsIgnoreCase(Json.str(it, "status"))) {
                return Json.obj("_status", 404, "_error", "Donation listing not found.");
            }
            boolean isAdmin = "ADMIN".equalsIgnoreCase(Json.str(user, "role"));
            if (!isAdmin && !Json.str(user, "id").equals(Json.str(it, "donorUserId"))) {
                return Json.obj("_status", 403, "_error", "You can only edit your own listings.");
            }
            if ("Completed".equalsIgnoreCase(Json.str(it, "status"))) {
                return Json.obj("_status", 400, "_error", "Completed donations cannot be modified.");
            }

            String name = Json.str(body, "name").trim();
            String category = Json.str(body, "category").trim();
            int qty = Json.numInt(body, "quantity", Json.numInt(it, "quantity", 1));
            String condition = Json.str(body, "condition").trim();
            String desc = Json.str(body, "description").trim();
            String loc = Json.str(body, "location").trim();
            String avail = Json.str(body, "availability").trim();
            String handover = Json.str(body, "handoverMethod").trim();
            List<Object> rawPhotos = Json.list(body, "photos");

            if (!name.isEmpty()) it.put("name", name);
            if (!category.isEmpty()) it.put("category", category);
            if (qty > 0) it.put("quantity", qty);
            if (VALID_CONDITIONS.contains(condition)) it.put("condition", condition);
            if (!desc.isEmpty()) it.put("description", desc);
            if (!loc.isEmpty()) it.put("location", loc);
            if (!avail.isEmpty()) it.put("availability", avail);
            if (!handover.isEmpty()) it.put("handoverMethod", handover);
            if (!rawPhotos.isEmpty()) it.put("photos", sanitizePhotoUrls(rawPhotos, Json.str(it, "category")));
            it.put("updatedAt", Instant.now().toString());

            return it;
        });

        if (result.containsKey("_error")) {
            Main.sendJson(ex, Json.numInt(result, "_status", 400), Json.obj("error", result.get("_error")));
            return;
        }
        Main.sendJson(ex, 200, Json.obj("item", result));
    }

    private void handleDeleteItem(HttpExchange ex, Map<String, Object> user, String itemId) throws IOException {
        Map<String, Object> res = store.write(v -> {
            Map<String, Object> it = v.findById("items", itemId);
            if (it == null) return Json.obj("_status", 404, "_error", "Listing not found.");
            boolean isAdmin = "ADMIN".equalsIgnoreCase(Json.str(user, "role"));
            if (!isAdmin && !Json.str(user, "id").equals(Json.str(it, "donorUserId"))) {
                return Json.obj("_status", 403, "_error", "You can only delete your own listings.");
            }
            if ("Completed".equalsIgnoreCase(Json.str(it, "status"))) {
                return Json.obj("_status", 400, "_error", "Completed listings remain in your donation history.");
            }
            it.put("status", "Removed");
            it.put("updatedAt", Instant.now().toString());
            for (Map<String, Object> r : v.requests()) {
                if (itemId.equals(Json.str(r, "itemId"))) {
                    String st = Json.str(r, "status");
                    if ("Pending".equals(st) || "Accepted".equals(st) || "Handover Scheduled".equals(st)) {
                        r.put("status", "Cancelled");
                        r.put("updatedAt", Instant.now().toString());
                        v.notifyUser(Json.str(r, "orgUserId"),
                                "Listing withdrawn",
                                "The donor withdrew \"" + Json.str(it, "name") + "\".",
                                "org-portal");
                    }
                }
            }
            return Json.obj("ok", true);
        });
        if (res.containsKey("_error")) {
            Main.sendJson(ex, Json.numInt(res, "_status", 400), Json.obj("error", res.get("_error")));
            return;
        }
        Main.sendJson(ex, 200, res);
    }

    // ---------- Organization Portal ----------

    private void handleOrgDashboard(HttpExchange ex, Map<String, Object> user) throws IOException {
        if (!"ORGANIZATION".equalsIgnoreCase(Json.str(user, "role")) && !"ADMIN".equalsIgnoreCase(Json.str(user, "role"))) {
            Main.sendJson(ex, 403, Json.obj("error", "Organization account required."));
            return;
        }
        String orgId = Json.str(user, "orgId");
        Map<String, Object> dash = store.read(v -> {
            Map<String, Object> org = v.findById("organizations", orgId);
            List<Map<String, Object>> sentRequests = new ArrayList<>();
            for (Map<String, Object> r : v.requests()) {
                if (orgId.equals(Json.str(r, "orgId"))) {
                    sentRequests.add(enrichRequestForParty(v, r));
                }
            }
            List<Map<String, Object>> myNeeds = new ArrayList<>();
            for (Map<String, Object> n : v.needs()) {
                if (orgId.equals(Json.str(n, "orgId"))) {
                    myNeeds.add(n);
                }
            }
            return Json.obj(
                    "organization", org,
                    "requests", sentRequests,
                    "needs", myNeeds
            );
        });
        Main.sendJson(ex, 200, dash);
    }

    private void handleUpdateOrgProfile(HttpExchange ex, Map<String, Object> user) throws IOException {
        if (!"ORGANIZATION".equalsIgnoreCase(Json.str(user, "role"))) {
            Main.sendJson(ex, 403, Json.obj("error", "Organization account required."));
            return;
        }
        Map<String, Object> body = readJsonBody(ex);
        if (body == null) return;
        String orgId = Json.str(user, "orgId");

        Map<String, Object> updated = store.write(v -> {
            Map<String, Object> org = v.findById("organizations", orgId);
            if (org == null) return null;
            String name = Json.str(body, "name").trim();
            String type = Json.str(body, "type").trim();
            String city = Json.str(body, "city").trim();
            String address = Json.str(body, "address").trim();
            String phone = Json.str(body, "contactPhone").trim();
            String desc = Json.str(body, "description").trim();
            if (!name.isEmpty()) org.put("name", name);
            if (VALID_ORG_TYPES.contains(type)) org.put("type", type);
            if (!city.isEmpty()) org.put("city", city);
            if (!address.isEmpty()) org.put("address", address);
            if (!phone.isEmpty()) org.put("contactPhone", phone);
            if (!desc.isEmpty()) org.put("description", desc);
            return org;
        });

        if (updated == null) {
            Main.sendJson(ex, 404, Json.obj("error", "Organization profile not found."));
            return;
        }
        Main.sendJson(ex, 200, Json.obj("organization", updated));
    }

    private void handleCreateNeed(HttpExchange ex, Map<String, Object> user) throws IOException {
        if (!"ORGANIZATION".equalsIgnoreCase(Json.str(user, "role"))) {
            Main.sendJson(ex, 403, Json.obj("error", "Organization account required."));
            return;
        }
        Map<String, Object> body = readJsonBody(ex);
        if (body == null) return;
        String itemNeeded = Json.str(body, "itemNeeded").trim();
        String category = Json.str(body, "category").trim();
        int quantity = Math.max(1, Json.numInt(body, "quantity", 1));
        String priority = Json.str(body, "priority").trim();
        String deadline = Json.str(body, "deadline").trim();
        String description = Json.str(body, "description").trim();

        if (itemNeeded.length() < 2 || category.isEmpty() || description.length() < 5) {
            Main.sendJson(ex, 400, Json.obj("error", "Item needed, category, and description are required."));
            return;
        }
        final String finalPriority = priority.isEmpty() ? "Standard" : priority;

        String orgId = Json.str(user, "orgId");
        Map<String, Object> res = store.write(v -> {
            Map<String, Object> org = v.findById("organizations", orgId);
            if (org == null) return Json.obj("_error", "Organization profile not found.");
            Map<String, Object> need = Json.obj(
                    "id", security.newId("need"),
                    "orgId", orgId,
                    "orgName", Json.str(org, "name"),
                    "orgType", Json.str(org, "type"),
                    "orgVerificationStatus", Json.str(org, "verificationStatus"),
                    "itemNeeded", itemNeeded,
                    "category", category,
                    "quantity", quantity,
                    "priority", finalPriority,
                    "deadline", deadline,
                    "location", Json.str(org, "city"),
                    "description", description,
                    "status", "Open",
                    "isDemo", false,
                    "createdAt", Instant.now().toString()
            );
            v.needs().add(0, need);
            return need;
        });
        if (res.containsKey("_error")) {
            Main.sendJson(ex, 404, Json.obj("error", res.get("_error")));
            return;
        }
        Main.sendJson(ex, 201, Json.obj("need", res));
    }

    private void handleUpdateNeed(HttpExchange ex, Map<String, Object> user, String needId) throws IOException {
        Map<String, Object> body = readJsonBody(ex);
        if (body == null) return;
        String orgId = Json.str(user, "orgId");

        Map<String, Object> res = store.write(v -> {
            Map<String, Object> n = v.findById("needs", needId);
            if (n == null) return Json.obj("_status", 404, "_error", "Need listing not found.");
            if (!orgId.equals(Json.str(n, "orgId")) && !"ADMIN".equalsIgnoreCase(Json.str(user, "role"))) {
                return Json.obj("_status", 403, "_error", "Not authorized.");
            }
            String st = Json.str(body, "status").trim();
            if ("Open".equals(st) || "Fulfilled".equals(st)) n.put("status", st);
            String priority = Json.str(body, "priority").trim();
            if (!priority.isEmpty()) n.put("priority", priority);
            return n;
        });
        if (res.containsKey("_error")) {
            Main.sendJson(ex, Json.numInt(res, "_status", 400), Json.obj("error", res.get("_error")));
            return;
        }
        Main.sendJson(ex, 200, Json.obj("need", res));
    }

    private void handleDeleteNeed(HttpExchange ex, Map<String, Object> user, String needId) throws IOException {
        String orgId = Json.str(user, "orgId");
        Map<String, Object> res = store.write(v -> {
            Map<String, Object> n = v.findById("needs", needId);
            if (n == null) return Json.obj("_status", 404, "_error", "Need listing not found.");
            if (!orgId.equals(Json.str(n, "orgId")) && !"ADMIN".equalsIgnoreCase(Json.str(user, "role"))) {
                return Json.obj("_status", 403, "_error", "Not authorized.");
            }
            v.needs().remove(n);
            return Json.obj("ok", true);
        });
        if (res.containsKey("_error")) {
            Main.sendJson(ex, Json.numInt(res, "_status", 400), Json.obj("error", res.get("_error")));
            return;
        }
        Main.sendJson(ex, 200, res);
    }

    // ---------- 9-Step Donation Request Workflow ----------

    private void handleCreateRequest(HttpExchange ex, Map<String, Object> user, String itemId) throws IOException {
        if (!"ORGANIZATION".equalsIgnoreCase(Json.str(user, "role"))) {
            Main.sendJson(ex, 403, Json.obj("error", "Only registered organizations can request donated items."));
            return;
        }
        Map<String, Object> body = readJsonBody(ex);
        if (body == null) return;
        String message = Json.str(body, "message").trim();
        int qtyReq = Math.max(1, Json.numInt(body, "quantityRequested", 1));
        String orgId = Json.str(user, "orgId");

        Map<String, Object> res = store.write(v -> {
            Map<String, Object> org = v.findById("organizations", orgId);
            if (org == null) return Json.obj("_status", 404, "_error", "Organization profile not found.");
            if (!"Verified".equalsIgnoreCase(Json.str(org, "verificationStatus"))) {
                return Json.obj("_status", 403, "_error", "Your organization must be verified by an administrator before requesting items.");
            }
            Map<String, Object> item = v.findById("items", itemId);
            if (item == null || "Removed".equalsIgnoreCase(Json.str(item, "status"))) {
                return Json.obj("_status", 404, "_error", "Donation item not found.");
            }
            if (Json.bool(item, "isDemo", false)) {
                return Json.obj("_status", 400, "_error", "This is a sample showcase item. Request live community donor listings instead.");
            }
            if (!"Available".equalsIgnoreCase(Json.str(item, "status")) && !"Requested".equalsIgnoreCase(Json.str(item, "status"))) {
                return Json.obj("_status", 400, "_error", "This item is no longer available for requests.");
            }
            for (Map<String, Object> r : v.requests()) {
                if (itemId.equals(Json.str(r, "itemId")) && orgId.equals(Json.str(r, "orgId"))) {
                    String st = Json.str(r, "status");
                    if ("Pending".equals(st) || "Accepted".equals(st) || "Handover Scheduled".equals(st)) {
                        return Json.obj("_status", 409, "_error", "You already have an active request for this item.");
                    }
                }
            }

            List<Object> photos = Json.list(item, "photos");
            String thumb = photos.isEmpty() ? "/assets/cat-other.svg" : String.valueOf(photos.get(0));
            String now = Instant.now().toString();
            List<Object> thread = new ArrayList<>();
            if (!message.isEmpty()) {
                thread.add(Json.obj(
                        "senderRole", "ORGANIZATION",
                        "senderName", Json.str(org, "name"),
                        "text", message,
                        "at", now
                ));
            }
            Map<String, Object> req = Json.obj(
                    "id", security.newId("req"),
                    "itemId", itemId,
                    "itemName", Json.str(item, "name"),
                    "itemPhoto", thumb,
                    "donorUserId", Json.str(item, "donorUserId"),
                    "donorName", Json.str(item, "donorName"),
                    "orgId", orgId,
                    "orgName", Json.str(org, "name"),
                    "orgUserId", Json.str(user, "id"),
                    "orgVerificationStatus", Json.str(org, "verificationStatus"),
                    "quantityRequested", Math.min(qtyReq, Math.max(1, Json.numInt(item, "quantity", 1))),
                    "message", message.isEmpty() ? "Requesting this item for our community program." : message,
                    "status", "Pending",
                    "handoverDate", "",
                    "handoverSpot", "",
                    "handoverNotes", "",
                    "donorHandedOver", false,
                    "orgConfirmedReceipt", false,
                    "messages", thread,
                    "isDemo", false,
                    "createdAt", now,
                    "updatedAt", now
            );
            v.requests().add(0, req);
            item.put("status", "Requested");
            item.put("updatedAt", now);

            v.notifyUser(Json.str(item, "donorUserId"),
                    "New donation request received",
                    Json.str(org, "name") + " requested \"" + Json.str(item, "name") + "\".",
                    "donor-portal");

            return req;
        });

        if (res.containsKey("_error")) {
            Main.sendJson(ex, Json.numInt(res, "_status", 400), Json.obj("error", res.get("_error")));
            return;
        }
        Main.sendJson(ex, 201, Json.obj("request", res));
    }

    private void handleAcceptRequest(HttpExchange ex, Map<String, Object> user, String reqId) throws IOException {
        Map<String, Object> body = readJsonBodyOptional(ex);
        String handoverDate = body != null ? Json.str(body, "handoverDate").trim() : "";
        String handoverSpot = body != null ? Json.str(body, "handoverSpot").trim() : "";

        Map<String, Object> res = store.write(v -> {
            Map<String, Object> req = v.findById("requests", reqId);
            if (req == null) return Json.obj("_status", 404, "_error", "Request not found.");
            if (!Json.str(user, "id").equals(Json.str(req, "donorUserId"))) {
                return Json.obj("_status", 403, "_error", "Only the donor can accept this request.");
            }
            if (!"Pending".equals(Json.str(req, "status"))) {
                return Json.obj("_status", 400, "_error", "Only pending requests can be accepted.");
            }
            String now = Instant.now().toString();
            boolean hasSchedule = !handoverDate.isEmpty() || !handoverSpot.isEmpty();
            req.put("status", hasSchedule ? "Handover Scheduled" : "Accepted");
            if (!handoverDate.isEmpty()) req.put("handoverDate", handoverDate);
            if (!handoverSpot.isEmpty()) req.put("handoverSpot", handoverSpot);
            req.put("updatedAt", now);

            Map<String, Object> item = v.findById("items", Json.str(req, "itemId"));
            if (item != null && hasSchedule) {
                item.put("status", "Handover Scheduled");
                item.put("updatedAt", now);
            }

            v.notifyUser(Json.str(req, "orgUserId"),
                    "Donation request accepted",
                    Json.str(req, "donorName") + " accepted your request for \"" + Json.str(req, "itemName") + "\".",
                    "org-portal");
            return enrichRequestForParty(v, req);
        });

        if (res.containsKey("_error")) {
            Main.sendJson(ex, Json.numInt(res, "_status", 400), Json.obj("error", res.get("_error")));
            return;
        }
        Main.sendJson(ex, 200, Json.obj("request", res));
    }

    private void handleDeclineRequest(HttpExchange ex, Map<String, Object> user, String reqId) throws IOException {
        Map<String, Object> res = store.write(v -> {
            Map<String, Object> req = v.findById("requests", reqId);
            if (req == null) return Json.obj("_status", 404, "_error", "Request not found.");
            if (!Json.str(user, "id").equals(Json.str(req, "donorUserId"))) {
                return Json.obj("_status", 403, "_error", "Only the donor can decline this request.");
            }
            if (!"Pending".equals(Json.str(req, "status"))) {
                return Json.obj("_status", 400, "_error", "Only pending requests can be declined.");
            }
            String now = Instant.now().toString();
            req.put("status", "Declined");
            req.put("updatedAt", now);

            String itemId = Json.str(req, "itemId");
            boolean anyOtherActive = v.requests().stream().anyMatch(r ->
                    itemId.equals(Json.str(r, "itemId")) && !reqId.equals(Json.str(r, "id"))
                            && Set.of("Pending", "Accepted", "Handover Scheduled").contains(Json.str(r, "status")));
            Map<String, Object> item = v.findById("items", itemId);
            if (item != null && !anyOtherActive && !"Completed".equals(Json.str(item, "status"))) {
                item.put("status", "Available");
                item.put("updatedAt", now);
            }

            v.notifyUser(Json.str(req, "orgUserId"),
                    "Request declined",
                    "Your request for \"" + Json.str(req, "itemName") + "\" was declined.",
                    "org-portal");
            return req;
        });

        if (res.containsKey("_error")) {
            Main.sendJson(ex, Json.numInt(res, "_status", 400), Json.obj("error", res.get("_error")));
            return;
        }
        Main.sendJson(ex, 200, Json.obj("request", res));
    }

    private void handleScheduleRequest(HttpExchange ex, Map<String, Object> user, String reqId) throws IOException {
        Map<String, Object> body = readJsonBody(ex);
        if (body == null) return;
        String date = Json.str(body, "handoverDate").trim();
        String spot = Json.str(body, "handoverSpot").trim();
        String notes = Json.str(body, "handoverNotes").trim();
        if (date.isEmpty() || spot.isEmpty()) {
            Main.sendJson(ex, 400, Json.obj("error", "Please enter both a handover date/time and a safe handover location."));
            return;
        }

        Map<String, Object> res = store.write(v -> {
            Map<String, Object> req = v.findById("requests", reqId);
            if (req == null) return Json.obj("_status", 404, "_error", "Request not found.");
            String uid = Json.str(user, "id");
            boolean isDonor = uid.equals(Json.str(req, "donorUserId"));
            boolean isOrg = uid.equals(Json.str(req, "orgUserId"));
            if (!isDonor && !isOrg) {
                return Json.obj("_status", 403, "_error", "Not authorized for this request.");
            }
            if (!"Accepted".equals(Json.str(req, "status")) && !"Handover Scheduled".equals(Json.str(req, "status"))) {
                return Json.obj("_status", 400, "_error", "Request must be accepted before scheduling handover.");
            }
            String now = Instant.now().toString();
            req.put("handoverDate", date);
            req.put("handoverSpot", spot);
            req.put("handoverNotes", notes);
            req.put("status", "Handover Scheduled");
            req.put("updatedAt", now);

            Map<String, Object> item = v.findById("items", Json.str(req, "itemId"));
            if (item != null) {
                item.put("status", "Handover Scheduled");
                item.put("updatedAt", now);
            }

            String targetUid = isDonor ? Json.str(req, "orgUserId") : Json.str(req, "donorUserId");
            String targetView = isDonor ? "org-portal" : "donor-portal";
            v.notifyUser(targetUid,
                    "Handover scheduled",
                    "Handover for \"" + Json.str(req, "itemName") + "\" set for " + date + " at " + spot + ".",
                    targetView);
            return enrichRequestForParty(v, req);
        });
        if (res.containsKey("_error")) {
            Main.sendJson(ex, Json.numInt(res, "_status", 400), Json.obj("error", res.get("_error")));
            return;
        }
        Main.sendJson(ex, 200, Json.obj("request", res));
    }

    private void handleDonorHandedOver(HttpExchange ex, Map<String, Object> user, String reqId) throws IOException {
        Map<String, Object> res = store.write(v -> {
            Map<String, Object> req = v.findById("requests", reqId);
            if (req == null) return Json.obj("_status", 404, "_error", "Request not found.");
            if (!Json.str(user, "id").equals(Json.str(req, "donorUserId"))) {
                return Json.obj("_status", 403, "_error", "Only the donor can mark this item as handed over.");
            }
            String st = Json.str(req, "status");
            if (!"Accepted".equals(st) && !"Handover Scheduled".equals(st)) {
                return Json.obj("_status", 400, "_error", "Request must be accepted or scheduled first.");
            }
            req.put("donorHandedOver", true);
            req.put("updatedAt", Instant.now().toString());
            if (Json.bool(req, "orgConfirmedReceipt", false)) {
                completeRequest(v, req);
            } else {
                v.notifyUser(Json.str(req, "orgUserId"),
                        "Please confirm receipt",
                        Json.str(req, "donorName") + " marked \"" + Json.str(req, "itemName") + "\" as handed over. Confirm receipt to complete.",
                        "org-portal");
            }
            return enrichRequestForParty(v, req);
        });
        if (res.containsKey("_error")) {
            Main.sendJson(ex, Json.numInt(res, "_status", 400), Json.obj("error", res.get("_error")));
            return;
        }
        Main.sendJson(ex, 200, Json.obj("request", res));
    }

    private void handleOrgConfirmReceipt(HttpExchange ex, Map<String, Object> user, String reqId) throws IOException {
        Map<String, Object> res = store.write(v -> {
            Map<String, Object> req = v.findById("requests", reqId);
            if (req == null) return Json.obj("_status", 404, "_error", "Request not found.");
            if (!Json.str(user, "id").equals(Json.str(req, "orgUserId"))) {
                return Json.obj("_status", 403, "_error", "Only the receiving organization can confirm receipt.");
            }
            String st = Json.str(req, "status");
            if (!"Accepted".equals(st) && !"Handover Scheduled".equals(st)) {
                return Json.obj("_status", 400, "_error", "Request must be accepted or scheduled first.");
            }
            req.put("orgConfirmedReceipt", true);
            completeRequest(v, req);
            return enrichRequestForParty(v, req);
        });
        if (res.containsKey("_error")) {
            Main.sendJson(ex, Json.numInt(res, "_status", 400), Json.obj("error", res.get("_error")));
            return;
        }
        Main.sendJson(ex, 200, Json.obj("request", res));
    }

    private void completeRequest(Store.StoreView v, Map<String, Object> req) {
        String now = Instant.now().toString();
        req.put("status", "Completed");
        req.put("donorHandedOver", true);
        req.put("orgConfirmedReceipt", true);
        req.put("updatedAt", now);

        Map<String, Object> item = v.findById("items", Json.str(req, "itemId"));
        if (item != null) {
            item.put("status", "Completed");
            item.put("updatedAt", now);
        }
        v.notifyUser(Json.str(req, "donorUserId"),
                "Donation completed",
                Json.str(req, "orgName") + " confirmed receipt of \"" + Json.str(req, "itemName") + "\". Thank you for sharing!",
                "donor-portal");
    }

    private void handleCancelRequest(HttpExchange ex, Map<String, Object> user, String reqId) throws IOException {
        Map<String, Object> res = store.write(v -> {
            Map<String, Object> req = v.findById("requests", reqId);
            if (req == null) return Json.obj("_status", 404, "_error", "Request not found.");
            String uid = Json.str(user, "id");
            boolean isDonor = uid.equals(Json.str(req, "donorUserId"));
            boolean isOrg = uid.equals(Json.str(req, "orgUserId"));
            if (!isDonor && !isOrg && !"ADMIN".equalsIgnoreCase(Json.str(user, "role"))) {
                return Json.obj("_status", 403, "_error", "Not authorized.");
            }
            String st = Json.str(req, "status");
            if ("Completed".equals(st) || "Declined".equals(st) || "Cancelled".equals(st)) {
                return Json.obj("_status", 400, "_error", "This request is already closed.");
            }
            String now = Instant.now().toString();
            req.put("status", "Cancelled");
            req.put("updatedAt", now);

            String itemId = Json.str(req, "itemId");
            Map<String, Object> item = v.findById("items", itemId);
            boolean anyOtherActive = v.requests().stream().anyMatch(r ->
                    itemId.equals(Json.str(r, "itemId")) && !reqId.equals(Json.str(r, "id"))
                            && Set.of("Pending", "Accepted", "Handover Scheduled").contains(Json.str(r, "status")));
            if (item != null && !anyOtherActive && !"Completed".equals(Json.str(item, "status"))) {
                item.put("status", "Available");
                item.put("updatedAt", now);
            }
            return req;
        });
        if (res.containsKey("_error")) {
            Main.sendJson(ex, Json.numInt(res, "_status", 400), Json.obj("error", res.get("_error")));
            return;
        }
        Main.sendJson(ex, 200, Json.obj("request", res));
    }

    private void handleRequestMessage(HttpExchange ex, Map<String, Object> user, String reqId) throws IOException {
        Map<String, Object> body = readJsonBody(ex);
        if (body == null) return;
        String text = Json.str(body, "text").trim();
        if (text.isEmpty()) {
            Main.sendJson(ex, 400, Json.obj("error", "Message cannot be empty."));
            return;
        }

        Map<String, Object> res = store.write(v -> {
            Map<String, Object> req = v.findById("requests", reqId);
            if (req == null) return Json.obj("_status", 404, "_error", "Request not found.");
            String uid = Json.str(user, "id");
            boolean isDonor = uid.equals(Json.str(req, "donorUserId"));
            boolean isOrg = uid.equals(Json.str(req, "orgUserId"));
            if (!isDonor && !isOrg) {
                return Json.obj("_status", 403, "_error", "Not authorized.");
            }
            List<Object> thread = Json.list(req, "messages");
            thread.add(Json.obj(
                    "senderRole", isDonor ? "DONOR" : "ORGANIZATION",
                    "senderName", Json.str(user, "fullName"),
                    "text", text,
                    "at", Instant.now().toString()
            ));
            req.put("messages", thread);
            req.put("updatedAt", Instant.now().toString());

            v.notifyUser(isDonor ? Json.str(req, "orgUserId") : Json.str(req, "donorUserId"),
                    "New handover message",
                    Json.str(user, "fullName") + " sent a note regarding \"" + Json.str(req, "itemName") + "\".",
                    isDonor ? "org-portal" : "donor-portal");

            return enrichRequestForParty(v, req);
        });
        if (res.containsKey("_error")) {
            Main.sendJson(ex, Json.numInt(res, "_status", 400), Json.obj("error", res.get("_error")));
            return;
        }
        Main.sendJson(ex, 200, Json.obj("request", res));
    }

    // ---------- Admin Panel ----------

    private void handleAdminOverview(HttpExchange ex) throws IOException {
        Map<String, Object> data = store.read(v -> {
            List<Map<String, Object>> safeUsers = new ArrayList<>();
            for (Map<String, Object> u : v.users()) {
                safeUsers.add(Json.obj(
                        "id", Json.str(u, "id"),
                        "fullName", Json.str(u, "fullName"),
                        "email", Json.str(u, "email"),
                        "role", Json.str(u, "role"),
                        "status", Json.str(u, "status"),
                        "orgId", Json.str(u, "orgId"),
                        "createdAt", Json.str(u, "createdAt")
                ));
            }
            return Json.obj(
                    "impact", v.realImpactStats(),
                    "organizations", v.organizations(),
                    "items", v.items(),
                    "requests", v.requests(),
                    "reports", v.reports(),
                    "users", safeUsers,
                    "categories", v.categories()
            );
        });
        Main.sendJson(ex, 200, data);
    }

    private void handleAdminReviewOrg(HttpExchange ex, String orgId) throws IOException {
        Map<String, Object> body = readJsonBody(ex);
        if (body == null) return;
        String decision = Json.str(body, "decision").trim().toLowerCase(Locale.ROOT);
        String note = Json.str(body, "note").trim();
        if (!decision.equals("verify") && !decision.equals("reject")) {
            Main.sendJson(ex, 400, Json.obj("error", "Decision must be 'verify' or 'reject'."));
            return;
        }

        Map<String, Object> res = store.write(v -> {
            Map<String, Object> org = v.findById("organizations", orgId);
            if (org == null) return Json.obj("_status", 404, "_error", "Organization not found.");
            String newStatus = decision.equals("verify") ? "Verified" : "Rejected";
            org.put("verificationStatus", newStatus);
            org.put("verificationNote", note.isEmpty() ? ("Organization " + newStatus.toLowerCase(Locale.ROOT) + " by administrator.") : note);

            for (Map<String, Object> n : v.needs()) {
                if (orgId.equals(Json.str(n, "orgId"))) {
                    n.put("orgVerificationStatus", newStatus);
                }
            }

            String ownerId = Json.str(org, "ownerUserId");
            if (!ownerId.isEmpty()) {
                v.notifyUser(ownerId,
                        "Organization status: " + newStatus,
                        decision.equals("verify")
                                ? "Congratulations! Your organization is now verified and can request donations."
                                : "Your organization verification was not approved. Note: " + Json.str(org, "verificationNote"),
                        "org-portal");
            }
            return org;
        });
        if (res.containsKey("_error")) {
            Main.sendJson(ex, Json.numInt(res, "_status", 404), Json.obj("error", res.get("_error")));
            return;
        }
        Main.sendJson(ex, 200, Json.obj("organization", res));
    }

    private void handleAdminUserStatus(HttpExchange ex, Map<String, Object> admin, String uid) throws IOException {
        if (uid.equals(Json.str(admin, "id"))) {
            Main.sendJson(ex, 400, Json.obj("error", "You cannot suspend your own active admin session."));
            return;
        }
        Map<String, Object> body = readJsonBody(ex);
        if (body == null) return;
        String status = Json.str(body, "status").trim().toLowerCase(Locale.ROOT);
        if (!status.equals("active") && !status.equals("suspended")) {
            Main.sendJson(ex, 400, Json.obj("error", "Status must be 'active' or 'suspended'."));
            return;
        }
        Map<String, Object> res = store.write(v -> {
            Map<String, Object> u = v.findById("users", uid);
            if (u == null) return Json.obj("_status", 404, "_error", "User not found.");
            u.put("status", status);
            return Json.obj("id", Json.str(u, "id"), "status", status);
        });
        if (res.containsKey("_error")) {
            Main.sendJson(ex, 404, Json.obj("error", res.get("_error")));
            return;
        }
        Main.sendJson(ex, 200, res);
    }

    private void handleAdminModerateItem(HttpExchange ex, String itemId) throws IOException {
        Map<String, Object> body = readJsonBody(ex);
        if (body == null) return;
        String action = Json.str(body, "action").trim().toLowerCase(Locale.ROOT);
        if (!action.equals("remove") && !action.equals("restore")) {
            Main.sendJson(ex, 400, Json.obj("error", "Action must be 'remove' or 'restore'."));
            return;
        }
        Map<String, Object> res = store.write(v -> {
            Map<String, Object> it = v.findById("items", itemId);
            if (it == null) return Json.obj("_status", 404, "_error", "Listing not found.");
            it.put("status", action.equals("remove") ? "Removed" : "Available");
            it.put("updatedAt", Instant.now().toString());
            if (action.equals("remove")) {
                v.notifyUser(Json.str(it, "donorUserId"),
                        "Listing removed by moderation",
                        "Your listing \"" + Json.str(it, "name") + "\" was removed by an administrator.",
                        "donor-portal");
            }
            return it;
        });
        if (res.containsKey("_error")) {
            Main.sendJson(ex, 404, Json.obj("error", res.get("_error")));
            return;
        }
        Main.sendJson(ex, 200, Json.obj("item", res));
    }

    private void handleAdminResolveReport(HttpExchange ex, String repId) throws IOException {
        Map<String, Object> body = readJsonBody(ex);
        if (body == null) return;
        String status = Json.str(body, "status").trim();
        String note = Json.str(body, "adminNote").trim();
        if (!status.equals("Resolved") && !status.equals("Dismissed")) status = "Resolved";

        final String finalStatus = status;
        Map<String, Object> res = store.write(v -> {
            Map<String, Object> r = v.findById("reports", repId);
            if (r == null) return Json.obj("_status", 404, "_error", "Report not found.");
            r.put("status", finalStatus);
            r.put("adminNote", note);
            return r;
        });
        if (res.containsKey("_error")) {
            Main.sendJson(ex, 404, Json.obj("error", res.get("_error")));
            return;
        }
        Main.sendJson(ex, 200, Json.obj("report", res));
    }

    private void handleAdminAddCategory(HttpExchange ex) throws IOException {
        Map<String, Object> body = readJsonBody(ex);
        if (body == null) return;
        String name = Json.str(body, "name").trim();
        String desc = Json.str(body, "description").trim();
        if (name.length() < 2) {
            Main.sendJson(ex, 400, Json.obj("error", "Category name is required."));
            return;
        }
        Map<String, Object> cat = store.write(v -> {
            int nextOrder = v.categories().size() + 1;
            Map<String, Object> c = Json.obj(
                    "id", security.newId("cat"),
                    "name", name,
                    "description", desc.isEmpty() ? "Useful community-shared essentials." : desc,
                    "imageUrl", "/assets/cat-other.svg",
                    "order", nextOrder
            );
            v.categories().add(c);
            return c;
        });
        Main.sendJson(ex, 201, Json.obj("category", cat));
    }

    private void handleAdminDeleteCategory(HttpExchange ex, String catId) throws IOException {
        boolean removed = store.write(v -> v.categories().removeIf(c -> catId.equals(Json.str(c, "id"))));
        if (!removed) {
            Main.sendJson(ex, 404, Json.obj("error", "Category not found."));
            return;
        }
        Main.sendJson(ex, 200, Json.obj("ok", true));
    }

    // ---------- Helpers ----------

    private Map<String, Object> currentUser(HttpExchange ex) {
        String cookieHeader = ex.getRequestHeaders().getFirst("Cookie");
        if (cookieHeader == null) return null;
        String token = null;
        for (String pair : cookieHeader.split(";")) {
            String[] kv = pair.trim().split("=", 2);
            if (kv.length == 2 && SESSION_COOKIE.equals(kv[0].trim())) {
                token = kv[1].trim();
                // Strip surrounding quotes (Java CookieManager may wrap values in quotes)
                if (token.startsWith("\"") && token.endsWith("\"") && token.length() >= 2) {
                    token = token.substring(1, token.length() - 1);
                }
                break;
            }
        }
        Security.SessionClaims claims = security.verifySessionToken(token);
        if (claims == null) return null;
        return store.read(v -> v.findById("users", claims.userId()));
    }

    private Map<String, Object> buildSafeUserPayload(Store.StoreView v, Map<String, Object> u) {
        String uid = Json.str(u, "id");
        String orgId = Json.str(u, "orgId");
        Map<String, Object> org = orgId.isEmpty() ? null : v.findById("organizations", orgId);
        long unread = v.notifications().stream()
                .filter(n -> uid.equals(Json.str(n, "userId")) && !Json.bool(n, "read", false))
                .count();
        return Json.obj(
                "id", uid,
                "fullName", Json.str(u, "fullName"),
                "email", Json.str(u, "email"),
                "role", Json.str(u, "role"),
                "status", Json.str(u, "status"),
                "orgId", orgId,
                "organization", org,
                "unreadNotifications", unread
        );
    }

    private Map<String, Object> publicItemView(Map<String, Object> it) {
        // Privacy-conscious: exposes city/area & donor first/display name, never private email/phone.
        return Json.obj(
                "id", Json.str(it, "id"),
                "donorName", Json.str(it, "donorName"),
                "name", Json.str(it, "name"),
                "category", Json.str(it, "category"),
                "quantity", Json.numInt(it, "quantity", 1),
                "condition", Json.str(it, "condition"),
                "description", Json.str(it, "description"),
                "location", Json.str(it, "location"),
                "availability", Json.str(it, "availability"),
                "handoverMethod", Json.str(it, "handoverMethod"),
                "photos", Json.list(it, "photos"),
                "status", Json.str(it, "status"),
                "isDemo", Json.bool(it, "isDemo", false),
                "createdAt", Json.str(it, "createdAt")
        );
    }

    private Map<String, Object> publicOrgView(Store.StoreView v, Map<String, Object> o) {
        String orgId = Json.str(o, "id");
        List<Map<String, Object>> activeNeeds = new ArrayList<>();
        for (Map<String, Object> n : v.needs()) {
            if (orgId.equals(Json.str(n, "orgId")) && "Open".equalsIgnoreCase(Json.str(n, "status"))) {
                activeNeeds.add(n);
            }
        }
        return Json.obj(
                "id", orgId,
                "name", Json.str(o, "name"),
                "type", Json.str(o, "type"),
                "city", Json.str(o, "city"),
                "address", Json.str(o, "address"),
                "description", Json.str(o, "description"),
                "imageUrl", Json.str(o, "imageUrl"),
                "verificationStatus", Json.str(o, "verificationStatus"),
                "isDemo", Json.bool(o, "isDemo", false),
                "needs", activeNeeds
        );
    }

    private Map<String, Object> enrichRequestForParty(Store.StoreView v, Map<String, Object> req) {
        Map<String, Object> copy = new LinkedHashMap<>(req);
        String st = Json.str(req, "status");
        // Reveal direct contact details ONLY once the donor accepts the request
        if ("Accepted".equals(st) || "Handover Scheduled".equals(st) || "Completed".equals(st)) {
            Map<String, Object> donor = v.findById("users", Json.str(req, "donorUserId"));
            Map<String, Object> org = v.findById("organizations", Json.str(req, "orgId"));
            if (donor != null) copy.put("donorEmail", Json.str(donor, "email"));
            if (org != null) {
                copy.put("orgContactPhone", Json.str(org, "contactPhone"));
                copy.put("orgContactEmail", Json.str(org, "contactEmail"));
                copy.put("orgAddress", Json.str(org, "address"));
            }
        }
        return copy;
    }

    private List<String> sanitizePhotoUrls(List<Object> raw, String category) {
        List<String> out = new ArrayList<>();
        for (Object p : raw) {
            String s = String.valueOf(p).trim();
            if (s.startsWith("/uploads/images/") || s.startsWith("/assets/")) {
                out.add(s);
            }
        }
        if (out.isEmpty()) {
            out.add(defaultCategoryImage(category));
        }
        return out;
    }

    private String defaultCategoryImage(String category) {
        return switch (category) {
            case "Clothes & Footwear" -> "/assets/cat-clothes.jpg";
            case "Books & Learning" -> "/assets/cat-books.jpg";
            case "Furniture" -> "/assets/cat-furniture.jpg";
            case "Electronics" -> "/assets/cat-electronics.jpg";
            case "Toys & Games" -> "/assets/cat-toys.jpg";
            case "Home Essentials" -> "/assets/cat-home.svg";
            case "Food & Grocery Essentials" -> "/assets/cat-food.svg";
            case "School Supplies" -> "/assets/cat-school.svg";
            case "Hygiene & Personal Care" -> "/assets/cat-hygiene.svg";
            case "Medical & Mobility Essentials" -> "/assets/cat-medical.svg";
            default -> "/assets/cat-other.svg";
        };
    }

    private String defaultOrgImage(String orgType) {
        return switch (orgType) {
            case "Orphanage", "Educational Institution" -> "/assets/org-orphanage.svg";
            case "Old Age Home" -> "/assets/org-elderly.svg";
            case "Shelter" -> "/assets/org-shelter.svg";
            default -> "/assets/org-learning.svg";
        };
    }

    private Map<String, Object> saveDocFromDataUrl(String originalName, String dataUrl) {
        String ext;
        String mime;
        if (dataUrl.startsWith("data:application/pdf;base64,")) {
            ext = ".pdf"; mime = "application/pdf";
        } else if (dataUrl.startsWith("data:image/png;base64,")) {
            ext = ".png"; mime = "image/png";
        } else if (dataUrl.startsWith("data:image/jpeg;base64,") || dataUrl.startsWith("data:image/jpg;base64,")) {
            ext = ".jpg"; mime = "image/jpeg";
        } else {
            return null;
        }
        int comma = dataUrl.indexOf(',');
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(dataUrl.substring(comma + 1));
        } catch (IllegalArgumentException e) {
            return null;
        }
        if (bytes.length > 6 * 1024 * 1024) return null;
        String docId = security.newId("doc");
        String storedName = docId + ext;
        try {
            Files.write(docsDir.resolve(storedName).normalize(), bytes);
        } catch (IOException e) {
            return null;
        }
        return Json.obj(
                "id", docId,
                "originalName", Security.sanitizeFilename(originalName),
                "storedName", storedName,
                "contentType", mime,
                "uploadedAt", Instant.now().toString()
        );
    }

    private void deleteStoredDocSilently(String docId) {
        try {
            for (String ext : List.of(".pdf", ".png", ".jpg")) {
                Files.deleteIfExists(docsDir.resolve(docId + ext));
            }
        } catch (IOException ignored) {}
    }

    private Map<String, Object> readJsonBody(HttpExchange ex) throws IOException {
        try (InputStream is = ex.getRequestBody()) {
            byte[] raw = is.readAllBytes();
            if (raw.length > 10 * 1024 * 1024) {
                Main.sendJson(ex, 413, Json.obj("error", "Payload too large."));
                return null;
            }
            String text = new String(raw, StandardCharsets.UTF_8);
            if (text.isBlank()) {
                Main.sendJson(ex, 400, Json.obj("error", "Request body is required."));
                return null;
            }
            return Json.parseObject(text);
        } catch (Exception e) {
            Main.sendJson(ex, 400, Json.obj("error", "Malformed JSON request: " + e.getMessage()));
            return null;
        }
    }

    private Map<String, Object> readJsonBodyOptional(HttpExchange ex) {
        try (InputStream is = ex.getRequestBody()) {
            byte[] raw = is.readAllBytes();
            if (raw.length == 0) return Map.of();
            String text = new String(raw, StandardCharsets.UTF_8);
            return text.isBlank() ? Map.of() : Json.parseObject(text);
        } catch (Exception e) {
            return Map.of();
        }
    }

    private static Map<String, String> parseQuery(String raw) {
        Map<String, String> out = new LinkedHashMap<>();
        if (raw == null || raw.isBlank()) return out;
        for (String pair : raw.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                String k = URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8);
                String val = URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
                out.put(k, val);
            }
        }
        return out;
    }

    private void setSessionCookie(HttpExchange ex, String token) {
        ex.getResponseHeaders().add("Set-Cookie",
                SESSION_COOKIE + "=" + token + "; Path=/; HttpOnly; SameSite=Lax; Max-Age=604800");
    }

    private void clearCookie(HttpExchange ex) {
        ex.getResponseHeaders().add("Set-Cookie",
                SESSION_COOKIE + "=; Path=/; HttpOnly; SameSite=Lax; Max-Age=0");
    }
}
