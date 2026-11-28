package kindlink;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Function;

/**
 * Thread-safe persistent JSON datastore for KindLink.
 * Separates clearly-labelled demo showcase data from verified live platform records.
 */
public final class Store {
    private final Path dbPath;
    private final Security security;
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
    private Map<String, Object> db;

    public Store(Path dbPath, Security security) {
        this.dbPath = dbPath;
        this.security = security;
        loadOrInit();
    }

    private void loadOrInit() {
        lock.writeLock().lock();
        try {
            if (Files.exists(dbPath)) {
                String raw = Files.readString(dbPath, StandardCharsets.UTF_8);
                this.db = Json.parseObject(raw);
                ensureDefaults();
            } else {
                this.db = new LinkedHashMap<>();
                seedInitialData();
                persist();
            }
        } catch (Exception e) {
            throw new IllegalStateException("Failed to initialize database at " + dbPath, e);
        } finally {
            lock.writeLock().unlock();
        }
    }

    private void ensureDefaults() {
        String[] collections = {
            "categories", "users", "organizations", "items",
            "needs", "requests", "reports", "notifications", "resetTokens"
        };
        boolean changed = false;
        for (String c : collections) {
            if (!(db.get(c) instanceof List<?>)) {
                db.put(c, new ArrayList<>());
                changed = true;
            }
        }
        if (list("categories").isEmpty()) {
            seedCategories();
            changed = true;
        }
        boolean hasAdmin = list("users").stream()
                .anyMatch(u -> "ADMIN".equalsIgnoreCase(Json.str(u, "role")));
        if (!hasAdmin) {
            seedAdmin();
            changed = true;
        }
        if (changed) persist();
    }

    public <T> T read(Function<StoreView, T> fn) {
        lock.readLock().lock();
        try {
            return fn.apply(new StoreView(this));
        } finally {
            lock.readLock().unlock();
        }
    }

    public <T> T write(Function<StoreView, T> fn) {
        lock.writeLock().lock();
        try {
            T result = fn.apply(new StoreView(this));
            persist();
            return result;
        } finally {
            lock.writeLock().unlock();
        }
    }

    @SuppressWarnings("unchecked")
    List<Map<String, Object>> list(String key) {
        Object val = db.get(key);
        if (val instanceof List<?> raw) {
            return (List<Map<String, Object>>) raw;
        }
        List<Map<String, Object>> fresh = new ArrayList<>();
        db.put(key, fresh);
        return fresh;
    }

    private void persist() {
        try {
            Files.createDirectories(dbPath.getParent());
            Path tmp = dbPath.resolveSibling(dbPath.getFileName() + ".tmp");
            Files.writeString(tmp, Json.stringifyPretty(db), StandardCharsets.UTF_8);
            Files.move(tmp, dbPath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (Exception e) {
            try {
                Path tmp = dbPath.resolveSibling(dbPath.getFileName() + ".tmp");
                Files.move(tmp, dbPath, StandardCopyOption.REPLACE_EXISTING);
            } catch (Exception ex) {
                throw new IllegalStateException("Failed to persist datastore", ex);
            }
        }
    }

    private void seedInitialData() {
        db.put("categories", new ArrayList<>());
        db.put("users", new ArrayList<>());
        db.put("organizations", new ArrayList<>());
        db.put("items", new ArrayList<>());
        db.put("needs", new ArrayList<>());
        db.put("requests", new ArrayList<>());
        db.put("reports", new ArrayList<>());
        db.put("notifications", new ArrayList<>());
        db.put("resetTokens", new ArrayList<>());

        seedCategories();
        seedAdmin();
        seedDemoShowcase();
    }

    private void seedAdmin() {
        String adminPass = System.getenv("KINDLINK_ADMIN_PASSWORD");
        if (adminPass == null || adminPass.isBlank()) {
            adminPass = "Admin@KindLink2026!";
        }
        String now = Instant.now().toString();
        list("users").add(Json.obj(
                "id", "usr_admin_root",
                "fullName", "KindLink Platform Admin",
                "email", "admin@kindlink.org",
                "passwordHash", security.hashPassword(adminPass),
                "role", "ADMIN",
                "status", "active",
                "orgId", "",
                "isDemo", false,
                "createdAt", now
        ));
    }

    private void seedCategories() {
        List<Map<String, Object>> cats = list("categories");
        cats.clear();
        Object[][] defs = {
            {"cat_clothes", "Clothes & Footwear", "Clean seasonal clothing, warm coats, children's wear, and sturdy shoes.", "/assets/cat-clothes.jpg"},
            {"cat_books", "Books & Learning", "Storybooks, textbooks, study guides, and community library volumes.", "/assets/cat-books.jpg"},
            {"cat_furniture", "Furniture", "Chairs, study desks, bookshelves, beds, and sturdy tables.", "/assets/cat-furniture.jpg"},
            {"cat_electronics", "Electronics", "Working laptops, tablets, study lamps, fans, and small appliances.", "/assets/cat-electronics.jpg"},
            {"cat_toys", "Toys & Games", "Clean puzzles, board games, wooden blocks, and sports gear.", "/assets/cat-toys.jpg"},
            {"cat_home", "Home Essentials", "Warm blankets, bed linens, cookware, and everyday household staples.", "/assets/cat-home.svg"},
            {"cat_food", "Food & Grocery Essentials", "Unopened non-perishable grains, lentils, dry rations, and pantry goods.", "/assets/cat-food.svg"},
            {"cat_school", "School Supplies", "Backpacks, notebooks, stationery kits, and geometry sets.", "/assets/cat-school.svg"},
            {"cat_hygiene", "Hygiene & Personal Care", "Sealed soaps, towels, toothbrushes, sanitary kits, and care essentials.", "/assets/cat-hygiene.svg"},
            {"cat_medical", "Medical & Mobility Essentials", "Walkers, wheelchairs, crutches, first-aid kits, and support cushions.", "/assets/cat-medical.svg"},
            {"cat_other", "Other Useful Goods", "Umbrellas, water bottles, storage crates, and helpful everyday gear.", "/assets/cat-other.svg"}
        };
        for (int i = 0; i < defs.length; i++) {
            cats.add(Json.obj(
                    "id", defs[i][0],
                    "name", defs[i][1],
                    "description", defs[i][2],
                    "imageUrl", defs[i][3],
                    "order", i + 1
            ));
        }
    }

    private void seedDemoShowcase() {
        String now = Instant.now().toString();
        List<Map<String, Object>> orgs = list("organizations");
        orgs.add(Json.obj(
                "id", "org_demo_asha",
                "ownerUserId", "",
                "name", "Asha Bal Bhavan Orphanage",
                "type", "Orphanage",
                "city", "Bengaluru",
                "address", "Indiranagar 2nd Stage, Bengaluru (Sample Location)",
                "contactPhone", "Hidden in Demo Mode",
                "contactEmail", "demo-orphanage@kindlink.example",
                "description", "Residential home and after-school learning sanctuary supporting 42 school-going children.",
                "imageUrl", "/assets/org-orphanage.svg",
                "verificationStatus", "Verified",
                "verificationNote", "Sample showcase organization for previewing directory layout.",
                "docIds", new ArrayList<>(),
                "isDemo", true,
                "createdAt", now
        ));
        orgs.add(Json.obj(
                "id", "org_demo_silveroaks",
                "ownerUserId", "",
                "name", "Silver Oaks Senior Living Home",
                "type", "Old Age Home",
                "city", "Pune",
                "address", "Kothrud Green Lane, Pune (Sample Location)",
                "contactPhone", "Hidden in Demo Mode",
                "contactEmail", "demo-seniors@kindlink.example",
                "description", "Community elder care residence offering dignified housing, mobility assistance, and daily companionship.",
                "imageUrl", "/assets/org-elderly.svg",
                "verificationStatus", "Verified",
                "verificationNote", "Sample showcase organization for previewing directory layout.",
                "docIds", new ArrayList<>(),
                "isDemo", true,
                "createdAt", now
        ));
        orgs.add(Json.obj(
                "id", "org_demo_harbor",
                "ownerUserId", "",
                "name", "Harbor Hope Community Shelter",
                "type", "Shelter",
                "city", "Mumbai",
                "address", "Bandra East Community Wing, Mumbai (Sample Location)",
                "contactPhone", "Hidden in Demo Mode",
                "contactEmail", "demo-shelter@kindlink.example",
                "description", "Night shelter and family transition center distributing warm clothing, hygiene packs, and dry rations.",
                "imageUrl", "/assets/org-shelter.svg",
                "verificationStatus", "Verified",
                "verificationNote", "Sample showcase organization for previewing directory layout.",
                "docIds", new ArrayList<>(),
                "isDemo", true,
                "createdAt", now
        ));
        orgs.add(Json.obj(
                "id", "org_demo_vidya",
                "ownerUserId", "",
                "name", "Vidya Neighborhood Learning NGO",
                "type", "NGO",
                "city", "New Delhi",
                "address", "Lajpat Nagar III, New Delhi (Sample Location)",
                "contactPhone", "Hidden in Demo Mode",
                "contactEmail", "demo-learning@kindlink.example",
                "description", "Grassroots literacy and digital bridge program running free community study rooms.",
                "imageUrl", "/assets/org-learning.svg",
                "verificationStatus", "Verified",
                "verificationNote", "Sample showcase organization for previewing directory layout.",
                "docIds", new ArrayList<>(),
                "isDemo", true,
                "createdAt", now
        ));

        List<Map<String, Object>> needs = list("needs");
        needs.add(Json.obj(
                "id", "need_demo_1",
                "orgId", "org_demo_asha",
                "orgName", "Asha Bal Bhavan Orphanage",
                "orgType", "Orphanage",
                "orgVerificationStatus", "Verified",
                "itemNeeded", "School backpacks & ruled notebooks",
                "category", "School Supplies",
                "quantity", 25,
                "priority", "Urgent",
                "deadline", "2026-12-15",
                "location", "Bengaluru",
                "description", "Preparing winter-term kits for primary and middle school students aged 7 to 14.",
                "status", "Open",
                "isDemo", true,
                "createdAt", now
        ));
        needs.add(Json.obj(
                "id", "need_demo_2",
                "orgId", "org_demo_silveroaks",
                "orgName", "Silver Oaks Senior Living Home",
                "orgType", "Old Age Home",
                "orgVerificationStatus", "Verified",
                "itemNeeded", "Warm woollen blankets & folding walkers",
                "category", "Medical & Mobility Essentials",
                "quantity", 12,
                "priority", "High",
                "deadline", "2026-12-20",
                "location", "Pune",
                "description", "Seeking lightweight folding walkers and clean single-bed blankets for winter evenings.",
                "status", "Open",
                "isDemo", true,
                "createdAt", now
        ));
        needs.add(Json.obj(
                "id", "need_demo_3",
                "orgId", "org_demo_harbor",
                "orgName", "Harbor Hope Community Shelter",
                "orgType", "Shelter",
                "orgVerificationStatus", "Verified",
                "itemNeeded", "Sealed hygiene kits & dry grocery essentials",
                "category", "Hygiene & Personal Care",
                "quantity", 40,
                "priority", "High",
                "deadline", "2026-12-30",
                "location", "Mumbai",
                "description", "Unopened soap bars, cotton towels, toothbrushes, and non-perishable rice/lentil packs.",
                "status", "Open",
                "isDemo", true,
                "createdAt", now
        ));
        needs.add(Json.obj(
                "id", "need_demo_4",
                "orgId", "org_demo_vidya",
                "orgName", "Vidya Neighborhood Learning NGO",
                "orgType", "NGO",
                "orgVerificationStatus", "Verified",
                "itemNeeded", "Working laptops & study desk lamps",
                "category", "Electronics",
                "quantity", 6,
                "priority", "Medium",
                "deadline", "",
                "location", "New Delhi",
                "description", "Refurbished or gently used laptops for evening coding and homework sessions.",
                "status", "Open",
                "isDemo", true,
                "createdAt", now
        ));

        List<Map<String, Object>> items = list("items");
        items.add(Json.obj(
                "id", "itm_demo_1",
                "donorUserId", "",
                "donorName", "Community Showcase Donor",
                "name", "Winter Knit Sweaters & Linen Shirts (Bundle of 8)",
                "category", "Clothes & Footwear",
                "quantity", 8,
                "condition", "Like New",
                "description", "Freshly laundered adult and teen sweaters plus casual cotton shirts in clean condition.",
                "location", "Bengaluru — Indiranagar",
                "availability", "Weekends 10am–5pm",
                "handoverMethod", "Public Community Spot",
                "photos", List.of("/assets/cat-clothes.jpg"),
                "status", "Available",
                "isDemo", true,
                "createdAt", now,
                "updatedAt", now
        ));
        items.add(Json.obj(
                "id", "itm_demo_2",
                "donorUserId", "",
                "donorName", "Community Showcase Donor",
                "name", "Illustrated Children's Storybooks & Encyclopedia Set",
                "category", "Books & Learning",
                "quantity", 18,
                "condition", "Good",
                "description", "Hardcover storybooks and science reference volumes suitable for ages 6–14.",
                "location", "New Delhi — South Extension",
                "availability", "Flexible Weekday Evenings",
                "handoverMethod", "Drop-off at Organization",
                "photos", List.of("/assets/cat-books.jpg"),
                "status", "Available",
                "isDemo", true,
                "createdAt", now,
                "updatedAt", now
        ));
        items.add(Json.obj(
                "id", "itm_demo_3",
                "donorUserId", "",
                "donorName", "Community Showcase Donor",
                "name", "Solid Oak Dining Chair & Side Table",
                "category", "Furniture",
                "quantity", 2,
                "condition", "Good",
                "description", "Sturdy solid-wood chair and compact round reading table with minor surface wear.",
                "location", "Pune — Kothrud",
                "availability", "Saturday Mornings",
                "handoverMethod", "Pickup from Verified Address",
                "photos", List.of("/assets/cat-furniture.jpg"),
                "status", "Available",
                "isDemo", true,
                "createdAt", now,
                "updatedAt", now
        ));
        items.add(Json.obj(
                "id", "itm_demo_4",
                "donorUserId", "",
                "donorName", "Community Showcase Donor",
                "name", "14-inch Student Laptop & Brass Study Lamp",
                "category", "Electronics",
                "quantity", 1,
                "condition", "Like New",
                "description", "Factory-reset laptop with charger, ideal for schoolwork and community learning labs.",
                "location", "New Delhi — Hauz Khas",
                "availability", "Weekdays after 6pm",
                "handoverMethod", "Public Community Spot",
                "photos", List.of("/assets/cat-electronics.jpg"),
                "status", "Available",
                "isDemo", true,
                "createdAt", now,
                "updatedAt", now
        ));
        items.add(Json.obj(
                "id", "itm_demo_5",
                "donorUserId", "",
                "donorName", "Community Showcase Donor",
                "name", "Handcrafted Wooden Blocks & Board Games",
                "category", "Toys & Games",
                "quantity", 5,
                "condition", "Like New",
                "description", "Complete wooden building block sets, chess board, and classic family games.",
                "location", "Mumbai — Bandra West",
                "availability", "Weekends",
                "handoverMethod", "Drop-off at Organization",
                "photos", List.of("/assets/cat-toys.jpg"),
                "status", "Available",
                "isDemo", true,
                "createdAt", now,
                "updatedAt", now
        ));
        items.add(Json.obj(
                "id", "itm_demo_6",
                "donorUserId", "",
                "donorName", "Community Showcase Donor",
                "name", "Canvas School Backpacks & Unopened Notebooks",
                "category", "School Supplies",
                "quantity", 10,
                "condition", "New",
                "description", "Unused school backpacks paired with packs of ruled notebooks and colored pencils.",
                "location", "Bengaluru — Koramangala",
                "availability", "Anytime with 24h notice",
                "handoverMethod", "Drop-off at Organization",
                "photos", List.of("/assets/cat-school.svg"),
                "status", "Available",
                "isDemo", true,
                "createdAt", now,
                "updatedAt", now
        ));
    }

    public static final class StoreView {
        private final Store store;

        StoreView(Store store) {
            this.store = store;
        }

        public List<Map<String, Object>> categories() { return store.list("categories"); }
        public List<Map<String, Object>> users() { return store.list("users"); }
        public List<Map<String, Object>> organizations() { return store.list("organizations"); }
        public List<Map<String, Object>> items() { return store.list("items"); }
        public List<Map<String, Object>> needs() { return store.list("needs"); }
        public List<Map<String, Object>> requests() { return store.list("requests"); }
        public List<Map<String, Object>> reports() { return store.list("reports"); }
        public List<Map<String, Object>> notifications() { return store.list("notifications"); }
        public List<Map<String, Object>> resetTokens() { return store.list("resetTokens"); }

        public Map<String, Object> findById(String collection, String id) {
            if (id == null || id.isBlank()) return null;
            for (Map<String, Object> row : store.list(collection)) {
                if (id.equals(Json.str(row, "id"))) return row;
            }
            return null;
        }

        public Map<String, Object> findUserByEmail(String email) {
            if (email == null || email.isBlank()) return null;
            String norm = email.trim().toLowerCase(Locale.ROOT);
            for (Map<String, Object> u : users()) {
                if (norm.equals(Json.str(u, "email").toLowerCase(Locale.ROOT))) return u;
            }
            return null;
        }

        public void notifyUser(String userId, String title, String body, String linkView) {
            if (userId == null || userId.isBlank()) return;
            notifications().add(0, Json.obj(
                    "id", store.security.newId("ntf"),
                    "userId", userId,
                    "title", title,
                    "body", body,
                    "linkView", linkView == null ? "home" : linkView,
                    "read", false,
                    "createdAt", Instant.now().toString()
            ));
        }

        /**
         * Computes strictly verified real-world impact stats (excluding demo showcase items/orgs).
         */
        public Map<String, Object> realImpactStats() {
            int realItemsListed = 0;
            int realCompletedHandoffs = 0;
            int realConnectedOrgs = 0;
            Set<String> realCities = new LinkedHashSet<>();

            for (Map<String, Object> item : items()) {
                if (Json.bool(item, "isDemo", false)) continue;
                if ("Removed".equalsIgnoreCase(Json.str(item, "status"))) continue;
                realItemsListed += Math.max(1, Json.numInt(item, "quantity", 1));
                String loc = Json.str(item, "location").trim();
                if (!loc.isEmpty()) {
                    String city = loc.split("[—,-]")[0].trim();
                    if (!city.isEmpty()) realCities.add(city.toLowerCase(Locale.ROOT));
                }
            }

            for (Map<String, Object> org : organizations()) {
                if (Json.bool(org, "isDemo", false)) continue;
                if ("Verified".equalsIgnoreCase(Json.str(org, "verificationStatus"))) {
                    realConnectedOrgs++;
                    String city = Json.str(org, "city").trim();
                    if (!city.isEmpty()) realCities.add(city.toLowerCase(Locale.ROOT));
                }
            }

            for (Map<String, Object> req : requests()) {
                if (Json.bool(req, "isDemo", false)) continue;
                if ("Completed".equalsIgnoreCase(Json.str(req, "status"))) {
                    realCompletedHandoffs++;
                }
            }

            long demoOrgs = organizations().stream().filter(o -> Json.bool(o, "isDemo", false)).count();
            long demoItems = items().stream().filter(i -> Json.bool(i, "isDemo", false)).count();

            return Json.obj(
                    "itemsDonated", realItemsListed,
                    "organizationsConnected", realConnectedOrgs,
                    "successfulHandoffs", realCompletedHandoffs,
                    "citiesReached", realCities.size(),
                    "hasLiveData", (realItemsListed + realConnectedOrgs + realCompletedHandoffs) > 0,
                    "demoOrgsCount", demoOrgs,
                    "demoItemsCount", demoItems
            );
        }
    }
}
