/* KindLink Core App, Router, Public Views, Browse, Orgs, Needs & Auth */
(() => {
  const KL = (window.KL = window.KL || {});

  KL.state = {
    user: null,
    categories: [],
    homeData: null,
    route: "home",
    authTab: "login",
    signupRole: "DONOR",
    browse: {
      q: "",
      category: "All",
      location: "",
      condition: "All",
      availability: "",
      sort: "newest",
      includeDemo: true
    }
  };

  KL.esc = (val) => {
    const s = val == null ? "" : String(val);
    return s
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;")
      .replace(/'/g, "&#39;");
  };

  KL.toast = (msg, isError = false) => {
    const stack = document.getElementById("toast-stack");
    const el = document.createElement("div");
    el.className = "toast" + (isError ? " error" : "");
    el.textContent = msg;
    stack.appendChild(el);
    setTimeout(() => el.remove(), 4200);
  };

  KL.api = async (url, opts = {}) => {
    const res = await fetch(url, {
      credentials: "same-origin",
      headers: { "Content-Type": "application/json", ...(opts.headers || {}) },
      ...opts
    });
    const text = await res.text();
    let data = {};
    try { data = text ? JSON.parse(text) : {}; } catch { data = { error: text }; }
    if (!res.ok) {
      throw new Error(data.error || `Request failed (${res.status})`);
    }
    return data;
  };

  KL.readFileAsDataUrl = (file) =>
    new Promise((resolve, reject) => {
      const r = new FileReader();
      r.onload = () => resolve(r.result);
      r.onerror = () => reject(new Error("Could not read selected file."));
      r.readAsDataURL(file);
    });

  KL.openModal = (html) => {
    const backdrop = document.getElementById("modal-backdrop");
    document.getElementById("modal-body").innerHTML = html;
    backdrop.hidden = false;
  };

  KL.closeModal = () => {
    const backdrop = document.getElementById("modal-backdrop");
    backdrop.hidden = true;
    document.getElementById("modal-body").innerHTML = "";
  };

  KL.renderOrgBadge = (status) => {
    if (status === "Verified") return `<span class="badge badge-verified">&#10003; Verified Organization</span>`;
    if (status === "Rejected") return `<span class="badge badge-rejected">Verification Declined</span>`;
    return `<span class="badge badge-pending">Verification Pending</span>`;
  };

  KL.renderStatusBadge = (status) => {
    const map = {
      Available: "badge-verified",
      Requested: "badge-pending",
      Pending: "badge-pending",
      Accepted: "badge-verified",
      "Handover Scheduled": "badge-verified",
      Completed: "badge-verified",
      Declined: "badge-rejected",
      Cancelled: "badge-neutral",
      Removed: "badge-danger",
      Urgent: "badge-danger",
      High: "badge-pending",
      Medium: "badge-verified",
      Standard: "badge-neutral"
    };
    return `<span class="badge ${map[status] || "badge-neutral"}">${KL.esc(status)}</span>`;
  };

  KL.refreshUser = async () => {
    try {
      const data = await KL.api("/api/auth/me");
      KL.state.user = data.user || null;
    } catch {
      KL.state.user = null;
    }
    renderNavbar();
  };

  function renderNavbar() {
    const u = KL.state.user;
    const actions = document.getElementById("nav-actions");
    const mobileActions = document.getElementById("mobile-drawer-actions");

    document.querySelectorAll(".nav-links a").forEach((a) => {
      a.classList.toggle("active", a.dataset.nav === KL.state.route);
    });

    if (!u) {
      const html = `
        <button class="btn btn-outline btn-sm" type="button" data-go-auth="login">Sign In</button>
        <button class="btn btn-primary btn-sm" type="button" data-go-auth="signup">Get Started</button>
      `;
      actions.innerHTML = html;
      mobileActions.innerHTML = html;
    } else {
      const portalRoute = u.role === "ADMIN" ? "admin" : u.role === "ORGANIZATION" ? "org-portal" : "donor-portal";
      const portalLabel = u.role === "ADMIN" ? "Admin Panel" : u.role === "ORGANIZATION" ? "Organization Portal" : "Donor Portal";
      const unread = Number(u.unreadNotifications || 0);
      const html = `
        <button class="notif-btn" type="button" id="open-notifs-btn" aria-label="Notifications">
          <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.9">
            <path d="M18 8a6 6 0 1 0-12 0c0 7-3 9-3 9h18s-3-2-3-9"/>
            <path d="M13.73 21a2 2 0 0 1-3.46 0"/>
          </svg>
          ${unread > 0 ? `<span class="notif-badge">${unread}</span>` : ""}
        </button>
        <button class="btn btn-primary btn-sm" type="button" data-nav="${portalRoute}">${portalLabel}</button>
        <button class="btn btn-outline btn-sm" type="button" id="logout-btn">Sign Out</button>
      `;
      actions.innerHTML = html;
      mobileActions.innerHTML = html;
    }

    document.querySelectorAll("[data-go-auth]").forEach((btn) => {
      btn.addEventListener("click", () => {
        KL.state.authTab = btn.dataset.goAuth;
        KL.navigate("auth");
      });
    });
    const logoutBtn = actions.querySelector("#logout-btn");
    const mobileLogout = mobileActions.querySelector("#logout-btn");
    [logoutBtn, mobileLogout].filter(Boolean).forEach((b) =>
      b.addEventListener("click", async () => {
        await KL.api("/api/auth/logout", { method: "POST" });
        KL.state.user = null;
        KL.toast("Signed out securely.");
        renderNavbar();
        KL.navigate("home");
      })
    );
    [actions.querySelector("#open-notifs-btn"), mobileActions.querySelector("#open-notifs-btn")]
      .filter(Boolean)
      .forEach((b) => b.addEventListener("click", () => KL.openNotificationsModal()));
  }

  KL.navigate = async (route, opts = {}) => {
    KL.state.route = route;
    if (opts.authTab) KL.state.authTab = opts.authTab;
    if (opts.signupRole) KL.state.signupRole = opts.signupRole;
    if (opts.category) KL.state.browse.category = opts.category;
    if (window.location.hash !== "#" + route) {
      history.replaceState(null, "", "#" + route);
    }
    const drawer = document.getElementById("mobile-drawer");
    drawer.hidden = true;
    document.getElementById("mobile-menu-btn").setAttribute("aria-expanded", "false");
    renderNavbar();
    window.scrollTo({ top: 0, behavior: "smooth" });
    await renderRoute();
  };

  async function renderRoute() {
    const main = document.getElementById("main-content");
    const r = KL.state.route;
    main.innerHTML = `<div class="container section-sm"><p class="card-text">Loading KindLink...</p></div>`;

    try {
      if (r === "home") await renderHome();
      else if (r === "browse") await renderBrowse();
      else if (r === "how-it-works") renderHowItWorksPage();
      else if (r === "organizations") await renderOrganizationsPage();
      else if (r === "needs") await renderNeedsPage();
      else if (r === "trust-safety") renderTrustSafetyPage();
      else if (r === "auth") renderAuthPage();
      else if (r === "donor-portal") await KL.renderDonorPortal();
      else if (r === "org-portal") await KL.renderOrgPortal();
      else if (r === "admin") await KL.renderAdminPortal();
      else await renderHome();
    } catch (err) {
      main.innerHTML = `<div class="container section-sm"><div class="alert alert-error">${KL.esc(err.message)}</div></div>`;
    }
  }

  // ---------- HOMEPAGE ----------

  async function renderHome() {
    const data = await KL.api("/api/home");
    KL.state.homeData = data;
    KL.state.categories = data.categories || [];
    const imp = data.impact || {};
    const main = document.getElementById("main-content");

    main.innerHTML = `
      <!-- Hero Section -->
      <section class="hero fade-in">
        <div class="container hero-grid">
          <div>
            <span class="eyebrow">Physical Goods Sharing &bull; Zero Money Transfers</span>
            <h1 class="hero-title">
              Give what you can.
              <span class="italic-green">Find what you need.</span>
            </h1>
            <p class="hero-desc">
              KindLink connects generous people with verified organizations that can put useful items to good use. From clothes and books to everyday essentials, every donation has the potential to make a difference.
            </p>
            <div class="hero-cta">
              <button class="btn btn-primary btn-lg" type="button" id="hero-donate-btn">Donate Items</button>
              <button class="btn btn-outline btn-lg" type="button" data-nav="browse">Find Donations</button>
            </div>
            <div class="hero-trust-note">
              <span>&#10003; Verified NGOs, Orphanages &amp; Senior Homes</span>
              <span>&#10003; Safe Direct Handovers</span>
              <span>&#10003; No Payments or Fees</span>
            </div>
          </div>

          <div class="hero-media">
            <div class="hero-frame">
              <img src="/assets/hero-community.jpg" alt="Community volunteers organizing donated clothes, books, and essential parcels in a sunlit room" />
            </div>
            <div class="hero-quote-card">
              <p>&ldquo;An item you no longer need could be exactly what someone else is looking for.&rdquo;</p>
            </div>
          </div>
        </div>
      </section>

      <!-- Impact Section -->
      <section class="impact-band">
        <div class="container">
          <div class="impact-head">
            <div>
              <span class="eyebrow gold">Live Platform Transparency</span>
              <h2 style="margin-top:10px;">Verified Community Impact</h2>
            </div>
            <div class="impact-honest-note">
              ${imp.hasLiveData
                ? "Live verified database totals (sample demo entries excluded)"
                : `Awaiting first live verified handoff &bull; ${imp.demoItemsCount || 0} demo items &amp; ${imp.demoOrgsCount || 0} sample orgs available to preview`}
            </div>
          </div>
          <div class="impact-grid">
            <div class="impact-card">
              <div class="impact-num" data-count="${Number(imp.itemsDonated || 0)}">0</div>
              <div class="impact-label">Items Donated</div>
              <div class="impact-sub">${imp.itemsDonated > 0 ? "Verified community listings" : "Live counter starts at 0"}</div>
            </div>
            <div class="impact-card">
              <div class="impact-num" data-count="${Number(imp.organizationsConnected || 0)}">0</div>
              <div class="impact-label">Organizations Connected</div>
              <div class="impact-sub">${imp.organizationsConnected > 0 ? "Admin-verified partners" : "Verified partners appear here"}</div>
            </div>
            <div class="impact-card">
              <div class="impact-num" data-count="${Number(imp.successfulHandoffs || 0)}">0</div>
              <div class="impact-label">Successful Handoffs</div>
              <div class="impact-sub">${imp.successfulHandoffs > 0 ? "Confirmed by both parties" : "Completed handovers tracked live"}</div>
            </div>
            <div class="impact-card">
              <div class="impact-num" data-count="${Number(imp.citiesReached || 0)}">0</div>
              <div class="impact-label">Cities Reached</div>
              <div class="impact-sub">${imp.citiesReached > 0 ? "Active neighborhoods" : "No fabricated numbers"}</div>
            </div>
          </div>
        </div>
      </section>

      <!-- How KindLink Works -->
      <section class="section">
        <div class="container">
          <div class="section-header centered">
            <span class="eyebrow">Simple, Dignified Process</span>
            <h2>How KindLink Works</h2>
            <p>Good things deserve a second life. Connect your unused essentials with organizations that can put them to meaningful use.</p>
          </div>
          <div class="steps-grid">
            <article class="step-card">
              <div class="step-num">1</div>
              <h3>Give Useful Items</h3>
              <p>List clean, usable items you no longer need — from winter coats and storybooks to laptops, walkers, and unopened groceries.</p>
            </article>
            <article class="step-card">
              <div class="step-num">2</div>
              <h3>Connect with Organizations</h3>
              <p>Admin-verified NGOs, orphanages, old age homes, and shelters discover your items or publish urgent community needs.</p>
            </article>
            <article class="step-card">
              <div class="step-num">3</div>
              <h3>Arrange a Handover</h3>
              <p>Accept a request, agree on a safe public handover or drop-off window, and confirm receipt once the items arrive safely.</p>
            </article>
          </div>
        </div>
      </section>

      <!-- Donation Categories -->
      <section class="section section-tinted">
        <div class="container">
          <div class="section-header">
            <span class="eyebrow">11 Essential Categories</span>
            <h2>Everything useful has a home</h2>
            <p>Explore what community organizations accept and put directly into the hands of people who need them.</p>
          </div>
          <div class="categories-grid">
            ${(data.categories || []).map((c) => `
              <article class="card">
                <div class="card-media">
                  <img src="${KL.esc(c.imageUrl)}" alt="${KL.esc(c.name)}" loading="lazy" />
                </div>
                <div class="card-body">
                  <h3 class="card-title">${KL.esc(c.name)}</h3>
                  <p class="card-text">${KL.esc(c.description)}</p>
                  <div class="card-footer">
                    <button class="link-arrow" type="button" data-browse-cat="${KL.esc(c.name)}">Browse Items &rarr;</button>
                  </div>
                </div>
              </article>
            `).join("")}
          </div>
        </div>
      </section>

      <!-- Featured Organizations -->
      <section class="section">
        <div class="container">
          <div class="section-header" style="display:flex;justify-content:space-between;align-items:flex-end;max-width:none;gap:20px;flex-wrap:wrap;">
            <div>
              <span class="eyebrow">Verified Community Partners</span>
              <h2>Featured Organizations</h2>
              <p>Clearly labelled sample organizations illustrate how verified shelters, orphanages, and senior homes share their needs until local organizations register.</p>
            </div>
            <div style="display:flex;gap:10px;flex-wrap:wrap;">
              <button class="btn btn-outline btn-sm" type="button" data-nav="needs">View All Needs</button>
              <button class="btn btn-primary btn-sm" type="button" data-nav="organizations">All Organizations</button>
            </div>
          </div>

          <div class="cards-grid-2">
            ${(data.featuredOrganizations || []).map((o) => renderOrgCardHtml(o)).join("")}
          </div>
        </div>
      </section>

      <!-- Why KindLink -->
      <section class="section section-tinted">
        <div class="container">
          <div class="section-header centered">
            <span class="eyebrow gold">Purposeful Reuse</span>
            <h2>Why KindLink?</h2>
          </div>
          <div class="why-grid">
            <div class="why-item">
              <div class="why-icon">&#10084;</div>
              <h3>Meaningful Purpose</h3>
              <p>Give unused household goods, clothes, and books a purposeful second chapter.</p>
            </div>
            <div class="why-item">
              <div class="why-icon">&#9733;</div>
              <h3>Real Resource Relief</h3>
              <p>Help orphanages, senior homes, and shelters receive exact items they urgently need.</p>
            </div>
            <div class="why-item">
              <div class="why-icon">&#9851;</div>
              <h3>Less Waste</h3>
              <p>Keep durable, functional furniture, electronics, and supplies out of landfills.</p>
            </div>
            <div class="why-item">
              <div class="why-icon">&#9829;</div>
              <h3>Stronger Local Bonds</h3>
              <p>Connect neighbors directly with grassroots organizations right in their city.</p>
            </div>
            <div class="why-item">
              <div class="why-icon">&#10003;</div>
              <h3>Transparent Handoffs</h3>
              <p>Every request, schedule, and confirmation is tracked clearly with zero middlemen.</p>
            </div>
          </div>
        </div>
      </section>

      <!-- Trust & Safety Section -->
      <section class="section">
        <div class="container">
          <div class="trust-panel">
            <div>
              <span class="eyebrow">Our Safety Standard</span>
              <h2 style="font-size:clamp(2rem,3.3vw,2.8rem);margin-top:14px;">Trust is built through transparency.</h2>
              <p style="color:var(--ink-muted);margin:16px 0 24px;">
                KindLink never handles money, commissions, or payments. Our focus is exclusively on verified, dignified sharing of physical goods.
              </p>
              <button class="btn btn-primary" type="button" data-nav="trust-safety">Read Safety Guidelines</button>
            </div>
            <div class="trust-list">
              <div class="trust-point"><strong>Document Verification</strong>Organizations submit registration proof reviewed manually by platform administrators.</div>
              <div class="trust-point"><strong>Visible Status Badges</strong>Pending, Verified, or Declined statuses are displayed openly on every profile.</div>
              <div class="trust-point"><strong>Open Organization Needs</strong>Donors can inspect what organizations actually need before committing items.</div>
              <div class="trust-point"><strong>Direct Handovers</strong>Donors and verified recipients coordinate handover times directly with privacy protection.</div>
              <div class="trust-point"><strong>Zero Payments Processed</strong>No financial donations, tips, or monetary transactions are ever processed on KindLink.</div>
              <div class="trust-point"><strong>Safe Public Meetings</strong>We encourage daytime handovers at verified organization premises or busy public spots.</div>
            </div>
          </div>
        </div>
      </section>

      <!-- Final Call to Action -->
      <section class="section-sm">
        <div class="container">
          <div class="cta-box">
            <h2>Make room for good.</h2>
            <p>Your unused things might be someone else's essentials.</p>
            <div class="cta-actions">
              <button class="btn btn-ivory btn-lg" type="button" id="cta-donate-btn">Start Donating</button>
              <button class="btn btn-gold btn-lg" type="button" id="cta-org-btn">Register Your Organization</button>
            </div>
          </div>
        </div>
      </section>
    `;

    animateCounters();
    bindDynamicNavButtons();

    document.getElementById("hero-donate-btn").addEventListener("click", () => {
      if (KL.state.user && (KL.state.user.role === "DONOR" || KL.state.user.role === "ADMIN")) KL.navigate("donor-portal");
      else KL.navigate("auth", { authTab: "signup", signupRole: "DONOR" });
    });
    document.getElementById("cta-donate-btn").addEventListener("click", () => {
      if (KL.state.user && (KL.state.user.role === "DONOR" || KL.state.user.role === "ADMIN")) KL.navigate("donor-portal");
      else KL.navigate("auth", { authTab: "signup", signupRole: "DONOR" });
    });
    document.getElementById("cta-org-btn").addEventListener("click", () => {
      if (KL.state.user && KL.state.user.role === "ORGANIZATION") KL.navigate("org-portal");
      else KL.navigate("auth", { authTab: "signup", signupRole: "ORGANIZATION" });
    });
  }

  function animateCounters() {
    document.querySelectorAll(".impact-num[data-count]").forEach((el) => {
      const target = Number(el.dataset.count || 0);
      if (target <= 0) { el.textContent = "0"; return; }
      const start = performance.now();
      const duration = 700;
      const tick = (now) => {
        const p = Math.min(1, (now - start) / duration);
        el.textContent = String(Math.round(target * (1 - Math.pow(1 - p, 3))));
        if (p < 1) requestAnimationFrame(tick);
      };
      requestAnimationFrame(tick);
    });
  }

  function renderOrgCardHtml(o) {
    const needs = o.needs || [];
    const needsSummary = needs.length
      ? needs.slice(0, 2).map((n) => `${n.itemNeeded} (${n.quantity})`).join(" &bull; ")
      : "No active needs posted right now.";
    return `
      <article class="card">
        <div class="card-media">
          <img src="${KL.esc(o.imageUrl || "/assets/org-learning.svg")}" alt="${KL.esc(o.name)}" loading="lazy" />
          <span class="badge-floating">${KL.renderOrgBadge(o.verificationStatus)}</span>
          ${o.isDemo ? `<span class="badge badge-demo badge-floating-right">Sample Demo Data</span>` : ""}
        </div>
        <div class="card-body">
          <div style="display:flex;justify-content:space-between;align-items:center;gap:8px;flex-wrap:wrap;">
            <span class="badge badge-neutral">${KL.esc(o.type)}</span>
            <span style="font-size:0.84rem;color:var(--ink-muted);">${KL.esc(o.city)}</span>
          </div>
          <h3 class="card-title">${KL.esc(o.name)}</h3>
          <p class="card-text">${KL.esc(o.description)}</p>
          <div class="meta-list" style="background:var(--bg);padding:10px 12px;border-radius:10px;border:1px solid var(--border);">
            <span style="font-size:0.78rem;font-weight:700;color:var(--primary);text-transform:uppercase;letter-spacing:0.05em;">Items Currently Needed</span>
            <span>${needsSummary}</span>
          </div>
          <div class="card-footer">
            <button class="btn btn-primary btn-sm" type="button" data-view-org="${KL.esc(o.id)}">View Needs</button>
            <button class="link-arrow" type="button" data-report-target="organization" data-report-id="${KL.esc(o.id)}" data-report-label="${KL.esc(o.name)}">Report</button>
          </div>
        </div>
      </article>
    `;
  }

  // ---------- BROWSE DONATIONS ----------

  async function renderBrowse() {
    if (!KL.state.categories.length) {
      const catRes = await KL.api("/api/categories");
      KL.state.categories = catRes.categories || [];
    }
    const b = KL.state.browse;
    const params = new URLSearchParams({
      q: b.q,
      category: b.category,
      location: b.location,
      condition: b.condition,
      availability: b.availability,
      sort: b.sort,
      includeDemo: String(b.includeDemo)
    });
    const res = await KL.api("/api/items?" + params.toString());
    const items = res.items || [];
    const main = document.getElementById("main-content");

    main.innerHTML = `
      <section class="page-hero">
        <div class="container">
          <span class="eyebrow">Community Sharing Catalog</span>
          <h1>Browse Donated Items</h1>
          <p>Discover useful items shared by generous individuals — completely free for verified NGOs, orphanages, old age homes, and shelters.</p>
        </div>
      </section>

      <section class="container portal-shell">
        <form class="filter-bar" id="browse-filter-form">
          <div class="field">
            <label for="f-q">Search Items</label>
            <input class="input" id="f-q" type="search" placeholder="Search blankets, books, laptops..." value="${KL.esc(b.q)}" />
          </div>
          <div class="field">
            <label for="f-cat">Category</label>
            <select id="f-cat">
              <option value="All">All Categories</option>
              ${KL.state.categories.map((c) => `<option value="${KL.esc(c.name)}" ${b.category === c.name ? "selected" : ""}>${KL.esc(c.name)}</option>`).join("")}
            </select>
          </div>
          <div class="field">
            <label for="f-loc">Location / City</label>
            <input class="input" id="f-loc" type="text" placeholder="e.g. Bengaluru, Pune" value="${KL.esc(b.location)}" />
          </div>
          <div class="field">
            <label for="f-cond">Condition</label>
            <select id="f-cond">
              ${["All", "New", "Like New", "Good", "Usable"].map((c) => `<option value="${c}" ${b.condition === c ? "selected" : ""}>${c}</option>`).join("")}
            </select>
          </div>
          <div class="field">
            <label for="f-sort">Sort By</label>
            <select id="f-sort">
              <option value="newest" ${b.sort === "newest" ? "selected" : ""}>Live &amp; Newest First</option>
              <option value="qty_desc" ${b.sort === "qty_desc" ? "selected" : ""}>Highest Quantity</option>
              <option value="oldest" ${b.sort === "oldest" ? "selected" : ""}>Oldest First</option>
            </select>
          </div>
          <button class="btn btn-primary" type="submit">Apply</button>
        </form>

        <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:20px;flex-wrap:wrap;gap:12px;">
          <div style="display:flex;align-items:center;gap:14px;flex-wrap:wrap;">
            <span style="font-size:0.9rem;color:var(--ink-muted);">Showing <strong>${items.length}</strong> available listing(s)</span>
            <label style="display:inline-flex;align-items:center;gap:6px;font-size:0.86rem;color:var(--ink-muted);cursor:pointer;">
              <input type="checkbox" id="f-demo-toggle" ${b.includeDemo ? "checked" : ""} />
              Include clearly labelled sample demo listings
            </label>
            <input class="input" id="f-avail" style="width:210px;padding:7px 11px;font-size:0.85rem;" type="text" placeholder="Filter availability (e.g. Weekends)" value="${KL.esc(b.availability)}" />
          </div>
          <button class="btn btn-outline btn-sm" type="button" id="reset-browse-btn">Reset Filters</button>
        </div>

        ${items.length === 0 ? `
          <div class="empty-state">
            <h3>No matching donations found</h3>
            <p>Try widening your filters or check back as community donors post new items.</p>
          </div>
        ` : `
          <div class="cards-grid-3">
            ${items.map((it) => `
              <article class="card">
                <div class="card-media">
                  <img src="${KL.esc((it.photos && it.photos[0]) || "/assets/cat-other.svg")}" alt="${KL.esc(it.name)}" loading="lazy" />
                  <span class="badge-floating">${KL.renderStatusBadge(it.status)}</span>
                  ${it.isDemo ? `<span class="badge badge-demo badge-floating-right">Demo Listing</span>` : ""}
                </div>
                <div class="card-body">
                  <div style="display:flex;justify-content:space-between;gap:8px;align-items:center;flex-wrap:wrap;">
                    <span class="badge badge-neutral">${KL.esc(it.category)}</span>
                    <span style="font-size:0.82rem;color:var(--primary);font-weight:600;">${KL.esc(it.condition)}</span>
                  </div>
                  <h3 class="card-title">${KL.esc(it.name)}</h3>
                  <div class="meta-list">
                    <div class="meta-row"><span>Quantity</span><strong>${KL.esc(it.quantity)}</strong></div>
                    <div class="meta-row"><span>Location</span><strong>${KL.esc(it.location)}</strong></div>
                    <div class="meta-row"><span>Availability</span><strong>${KL.esc(it.availability)}</strong></div>
                  </div>
                  <div class="card-footer">
                    <button class="btn btn-primary btn-sm" type="button" data-open-item="${KL.esc(it.id)}">Request Item</button>
                    <button class="link-arrow" type="button" data-open-item="${KL.esc(it.id)}">Details &rarr;</button>
                  </div>
                </div>
              </article>
            `).join("")}
          </div>
        `}
      </section>
    `;

    document.getElementById("browse-filter-form").addEventListener("submit", (e) => {
      e.preventDefault();
      KL.state.browse.q = document.getElementById("f-q").value.trim();
      KL.state.browse.category = document.getElementById("f-cat").value;
      KL.state.browse.location = document.getElementById("f-loc").value.trim();
      KL.state.browse.condition = document.getElementById("f-cond").value;
      KL.state.browse.availability = document.getElementById("f-avail").value.trim();
      KL.state.browse.sort = document.getElementById("f-sort").value;
      KL.state.browse.includeDemo = document.getElementById("f-demo-toggle").checked;
      renderBrowse();
    });
    document.getElementById("f-demo-toggle").addEventListener("change", (e) => {
      KL.state.browse.includeDemo = e.target.checked;
      renderBrowse();
    });
    document.getElementById("reset-browse-btn").addEventListener("click", () => {
      KL.state.browse = { q: "", category: "All", location: "", condition: "All", availability: "", sort: "newest", includeDemo: true };
      renderBrowse();
    });
    bindDynamicNavButtons();
  }

  // ---------- ORGANIZATIONS & NEEDS ----------

  async function renderOrganizationsPage() {
    const res = await KL.api("/api/organizations");
    const orgs = res.organizations || [];
    const main = document.getElementById("main-content");

    main.innerHTML = `
      <section class="page-hero">
        <div class="container">
          <span class="eyebrow">Community Directory</span>
          <h1>Organizations on KindLink</h1>
          <p>Browse NGOs, orphanages, old age homes, and community shelters. Sample demo profiles are clearly marked until local organizations verify.</p>
          <div style="margin-top:18px;display:flex;gap:12px;flex-wrap:wrap;">
            <button class="btn btn-primary btn-sm" type="button" data-nav="needs">View Open Organization Needs</button>
            <button class="btn btn-outline btn-sm" type="button" data-go-signup-org="1">Register Your Organization</button>
          </div>
        </div>
      </section>
      <section class="container portal-shell">
        <div class="cards-grid-2">
          ${orgs.map((o) => renderOrgCardHtml(o)).join("")}
        </div>
      </section>
    `;
    bindDynamicNavButtons();
    document.querySelectorAll("[data-go-signup-org]").forEach((b) =>
      b.addEventListener("click", () => KL.navigate("auth", { authTab: "signup", signupRole: "ORGANIZATION" }))
    );
  }

  async function renderNeedsPage() {
    const res = await KL.api("/api/needs");
    const needs = res.needs || [];
    const main = document.getElementById("main-content");

    main.innerHTML = `
      <section class="page-hero">
        <div class="container">
          <span class="eyebrow gold">Direct Community Requests</span>
          <h1>Current Organization Needs</h1>
          <p>See what verified orphanages, senior homes, shelters, and NGOs actively require right now — and donate matching items directly.</p>
        </div>
      </section>
      <section class="container portal-shell">
        <div class="cards-grid-2">
          ${needs.map((n) => `
            <article class="card">
              <div class="card-body">
                <div style="display:flex;justify-content:space-between;align-items:center;gap:8px;flex-wrap:wrap;">
                  ${KL.renderOrgBadge(n.orgVerificationStatus)}
                  <div style="display:flex;gap:6px;">
                    ${KL.renderStatusBadge(n.priority)}
                    ${n.isDemo ? `<span class="badge badge-demo">Demo Need</span>` : ""}
                  </div>
                </div>
                <h3 class="card-title">${KL.esc(n.itemNeeded)}</h3>
                <p style="margin:0;font-weight:600;color:var(--primary);font-size:0.92rem;">${KL.esc(n.orgName)} &bull; ${KL.esc(n.orgType)}</p>
                <p class="card-text">${KL.esc(n.description)}</p>
                <div class="meta-list">
                  <div class="meta-row"><span>Quantity Needed</span><strong>${KL.esc(n.quantity)}</strong></div>
                  <div class="meta-row"><span>Category</span><strong>${KL.esc(n.category)}</strong></div>
                  <div class="meta-row"><span>Location</span><strong>${KL.esc(n.location)}</strong></div>
                  ${n.deadline ? `<div class="meta-row"><span>Target Date</span><strong>${KL.esc(n.deadline)}</strong></div>` : ""}
                </div>
                <div class="card-footer">
                  <button class="btn btn-primary btn-sm" type="button" data-fulfill-need="${KL.esc(n.category)}">Donate Matching Items</button>
                  <button class="link-arrow" type="button" data-view-org="${KL.esc(n.orgId)}">Organization Profile &rarr;</button>
                </div>
              </div>
            </article>
          `).join("")}
        </div>
      </section>
    `;
    bindDynamicNavButtons();
    document.querySelectorAll("[data-fulfill-need]").forEach((btn) =>
      btn.addEventListener("click", () => {
        if (KL.state.user && KL.state.user.role === "DONOR") KL.navigate("donor-portal");
        else KL.navigate("auth", { authTab: "signup", signupRole: "DONOR" });
      })
    );
  }

  // ---------- HOW IT WORKS & TRUST & SAFETY ----------

  function renderHowItWorksPage() {
    const main = document.getElementById("main-content");
    main.innerHTML = `
      <section class="page-hero">
        <div class="container">
          <span class="eyebrow">9-Step Request &amp; Handover Workflow</span>
          <h1>How KindLink Works</h1>
          <p>From listing unused physical items to confirmed delivery at a verified organization, every step is transparent and safe.</p>
        </div>
      </section>
      <section class="container portal-shell">
        <div class="steps-grid" style="margin-bottom:36px;">
          <div class="step-card"><div class="step-num">1</div><h3>List Useful Items</h3><p>Upload photos, select one of 11 categories, specify condition (New, Like New, Good, Usable), quantity, and preferred handover method.</p></div>
          <div class="step-card"><div class="step-num">2</div><h3>Verified Orgs Request</h3><p>Admin-verified NGOs, orphanages, old age homes, and shelters browse listings and send structured item requests.</p></div>
          <div class="step-card"><div class="step-num">3</div><h3>Safe Handover &amp; Receipt</h3><p>Donor accepts, both parties schedule a public handover spot, donor marks handed over, and the organization confirms receipt.</p></div>
        </div>
        <div class="panel">
          <h2 style="font-size:1.8rem;margin-bottom:16px;">Complete Request Lifecycle</h2>
          <div class="workflow-track">
            <span class="wf-step done">1. Organization discovers item</span>
            <span class="wf-step done">2. Sends request</span>
            <span class="wf-step done">3. Donor notified</span>
            <span class="wf-step done">4. Donor accepts or declines</span>
            <span class="wf-step done">5. Status visible to both</span>
            <span class="wf-step done">6. Handover Scheduled</span>
            <span class="wf-step done">7. Donor marks handed over</span>
            <span class="wf-step done">8. Org confirms receipt</span>
            <span class="wf-step done">9. Marked Completed</span>
          </div>
          <div style="margin-top:20px;display:flex;gap:12px;flex-wrap:wrap;">
            <button class="btn btn-primary" type="button" data-nav="browse">Browse Available Items</button>
            <button class="btn btn-outline" type="button" data-nav="trust-safety">Trust &amp; Safety Guidelines</button>
          </div>
        </div>
      </section>
    `;
    bindDynamicNavButtons();
  }

  function renderTrustSafetyPage() {
    const main = document.getElementById("main-content");
    main.innerHTML = `
      <section class="page-hero">
        <div class="container">
          <span class="eyebrow">Trust &amp; Safety Architecture</span>
          <h1>Trust is built through transparency.</h1>
          <p>KindLink enforces strict verification, privacy-conscious contact sharing, and zero financial transactions.</p>
        </div>
      </section>
      <section class="container portal-shell">
        <div class="cards-grid-2">
          <div class="panel">
            <h3>Organization Verification</h3>
            <p class="card-text" style="margin-top:8px;">Every recipient organization must submit registration documents during signup. Documents are stored privately and reviewed exclusively by KindLink administrators before an organization receives a Verified badge or can request items.</p>
          </div>
          <div class="panel">
            <h3>Safe Public Handover Guidelines</h3>
            <p class="card-text" style="margin-top:8px;">We recommend scheduling handovers during daylight hours at the verified organization's official facility or a busy public community landmark. Avoid sharing home addresses publicly.</p>
          </div>
          <div class="panel">
            <h3>Privacy-Conscious Contact Details</h3>
            <p class="card-text" style="margin-top:8px;">Public item cards never display your phone number or email address. Direct contact details are shared only between the donor and recipient organization after a request is accepted.</p>
          </div>
          <div class="panel">
            <h3>No Money, No Payments</h3>
            <p class="card-text" style="margin-top:8px;">KindLink never processes cash, card, UPI, or monetary transfers. Any listing or account asking for money should be reported immediately using the Report button.</p>
          </div>
        </div>
      </section>
    `;
  }

  // ---------- AUTHENTICATION ----------

  function renderAuthPage() {
    const main = document.getElementById("main-content");
    const tab = KL.state.authTab || "login";
    const sRole = KL.state.signupRole || "DONOR";

    main.innerHTML = `
      <section class="container">
        <div class="auth-wrap fade-in">
          <div style="display:flex;justify-content:space-between;align-items:center;gap:12px;flex-wrap:wrap;margin-bottom:24px;">
            <div class="tabs">
              <button class="tab-btn ${tab === "login" ? "active" : ""}" type="button" data-auth-tab="login">Sign In</button>
              <button class="tab-btn ${tab === "signup" ? "active" : ""}" type="button" data-auth-tab="signup">Create Account</button>
              <button class="tab-btn ${tab === "forgot" ? "active" : ""}" type="button" data-auth-tab="forgot">Forgot Password</button>
            </div>
          </div>

          ${tab === "login" ? `
            <h1 style="font-size:2.1rem;margin-bottom:6px;">Welcome back</h1>
            <p class="card-text" style="margin-bottom:22px;">Sign in to manage your donations, organization requests, or platform administration.</p>
            <form id="login-form" style="display:flex;flex-direction:column;gap:16px;">
              <div class="field">
                <label for="l-email">Email Address</label>
                <input class="input" id="l-email" type="email" required placeholder="you@example.org" />
              </div>
              <div class="field">
                <label for="l-pass">Password</label>
                <input class="input" id="l-pass" type="password" required placeholder="Enter your password" />
              </div>
              <div id="login-err" class="alert alert-error" hidden></div>
              <button class="btn btn-primary btn-lg" type="submit">Sign In</button>
            </form>
            <div class="alert alert-info" style="margin-top:22px;margin-bottom:0;">
              <strong>Local Verification &amp; Admin Access:</strong><br/>
              Initial administrator credentials for local review: <code>admin@kindlink.org</code> / <code>Admin@KindLink2026!</code>
            </div>
          ` : ""}

          ${tab === "signup" ? `
            <h1 style="font-size:2.1rem;margin-bottom:6px;">Join KindLink</h1>
            <p class="card-text" style="margin-bottom:20px;">Choose whether you are donating physical items or registering a recipient organization.</p>
            <form id="signup-form" style="display:flex;flex-direction:column;gap:16px;">
              <div class="field">
                <label for="s-role">Account Type</label>
                <select id="s-role">
                  <option value="DONOR" ${sRole === "DONOR" ? "selected" : ""}>Donor Account (Share unused physical goods)</option>
                  <option value="ORGANIZATION" ${sRole === "ORGANIZATION" ? "selected" : ""}>Organization Account (NGO, Orphanage, Old Age Home, Shelter)</option>
                </select>
              </div>
              <div class="form-grid-2">
                <div class="field">
                  <label for="s-name">Full Name</label>
                  <input class="input" id="s-name" type="text" required placeholder="Your full name" />
                </div>
                <div class="field">
                  <label for="s-email">Email Address</label>
                  <input class="input" id="s-email" type="email" required placeholder="name@domain.org" />
                </div>
              </div>
              <div class="form-grid-2">
                <div class="field">
                  <label for="s-pass">Password (8+ characters)</label>
                  <input class="input" id="s-pass" type="password" minlength="8" required />
                </div>
                <div class="field">
                  <label for="s-confirm">Confirm Password</label>
                  <input class="input" id="s-confirm" type="password" minlength="8" required />
                </div>
              </div>

              <div id="org-extra-fields" ${sRole === "ORGANIZATION" ? "" : "hidden"} style="display:flex;flex-direction:column;gap:14px;padding:18px;background:var(--bg);border:1px solid var(--border);border-radius:12px;">
                <strong style="color:var(--primary);font-size:0.95rem;">Organization Details &amp; Verification</strong>
                <div class="form-grid-2">
                  <div class="field">
                    <label for="s-org-name">Organization Name</label>
                    <input class="input" id="s-org-name" type="text" placeholder="e.g. Hope Valley Children's Home" />
                  </div>
                  <div class="field">
                    <label for="s-org-type">Organization Type</label>
                    <select id="s-org-type">
                      <option value="NGO">NGO</option>
                      <option value="Orphanage">Orphanage</option>
                      <option value="Old Age Home">Old Age Home</option>
                      <option value="Shelter">Shelter</option>
                      <option value="Community Centre">Community Centre</option>
                      <option value="Educational Institution">Educational Institution</option>
                      <option value="Other">Other</option>
                    </select>
                  </div>
                </div>
                <div class="form-grid-2">
                  <div class="field">
                    <label for="s-org-city">City / Area</label>
                    <input class="input" id="s-org-city" type="text" placeholder="e.g. Bengaluru" />
                  </div>
                  <div class="field">
                    <label for="s-org-phone">Contact Phone</label>
                    <input class="input" id="s-org-phone" type="text" placeholder="Official contact number" />
                  </div>
                </div>
                <div class="field">
                  <label for="s-org-address">Full Street Address</label>
                  <input class="input" id="s-org-address" type="text" placeholder="Building, street, neighborhood" />
                </div>
                <div class="field">
                  <label for="s-org-desc">Organization Description</label>
                  <textarea id="s-org-desc" placeholder="Describe who your organization serves and how donations are used..."></textarea>
                </div>
                <div class="field">
                  <label for="s-org-doc">Proof of Registration / Supporting Document (PDF, PNG, JPG)</label>
                  <input class="input" id="s-org-doc" type="file" accept=".pdf,image/png,image/jpeg" />
                  <small style="color:var(--ink-muted);">Stored privately and accessible only to platform administrators for verification.</small>
                </div>
              </div>

              <div id="signup-err" class="alert alert-error" hidden></div>
              <button class="btn btn-primary btn-lg" type="submit">Create Account</button>
            </form>
          ` : ""}

          ${tab === "forgot" ? `
            <h1 style="font-size:2.1rem;margin-bottom:6px;">Reset Password</h1>
            <p class="card-text" style="margin-bottom:20px;">Generate a 15-minute verification code and set a new secure password.</p>
            <form id="forgot-req-form" style="display:flex;flex-direction:column;gap:14px;margin-bottom:24px;">
              <div class="field">
                <label for="fp-email">Registered Email</label>
                <input class="input" id="fp-email" type="email" required placeholder="you@example.org" />
              </div>
              <button class="btn btn-outline" type="submit">Generate Reset Code</button>
            </form>
            <div id="fp-result" class="alert alert-info" hidden></div>
            <form id="forgot-confirm-form" style="display:flex;flex-direction:column;gap:14px;">
              <div class="field">
                <label for="fp-code">Verification Reset Code</label>
                <input class="input" id="fp-code" type="text" required placeholder="Paste reset code" />
              </div>
              <div class="form-grid-2">
                <div class="field">
                  <label for="fp-new">New Password (8+ chars)</label>
                  <input class="input" id="fp-new" type="password" minlength="8" required />
                </div>
                <div class="field">
                  <label for="fp-confirm">Confirm New Password</label>
                  <input class="input" id="fp-confirm" type="password" minlength="8" required />
                </div>
              </div>
              <button class="btn btn-primary" type="submit">Update Password</button>
            </form>
          ` : ""}
        </div>
      </section>
    `;

    document.querySelectorAll("[data-auth-tab]").forEach((b) =>
      b.addEventListener("click", () => {
        KL.state.authTab = b.dataset.authTab;
        renderAuthPage();
      })
    );

    if (tab === "login") {
      document.getElementById("login-form").addEventListener("submit", async (e) => {
        e.preventDefault();
        const errBox = document.getElementById("login-err");
        errBox.hidden = true;
        try {
          const res = await KL.api("/api/auth/login", {
            method: "POST",
            body: JSON.stringify({
              email: document.getElementById("l-email").value.trim(),
              password: document.getElementById("l-pass").value
            })
          });
          KL.state.user = res.user;
          KL.toast("Signed in as " + res.user.fullName);
          const role = res.user.role;
          KL.navigate(role === "ADMIN" ? "admin" : role === "ORGANIZATION" ? "org-portal" : "donor-portal");
        } catch (err) {
          errBox.textContent = err.message;
          errBox.hidden = false;
        }
      });
    }

    if (tab === "signup") {
      const roleSel = document.getElementById("s-role");
      const orgBox = document.getElementById("org-extra-fields");
      const syncOrgBox = () => {
        const isOrg = roleSel.value === "ORGANIZATION";
        orgBox.hidden = !isOrg;
        orgBox.style.display = isOrg ? "flex" : "none";
      };
      syncOrgBox();
      roleSel.addEventListener("change", syncOrgBox);

      document.getElementById("signup-form").addEventListener("submit", async (e) => {
        e.preventDefault();
        const errBox = document.getElementById("signup-err");
        errBox.hidden = true;
        try {
          const accountType = roleSel.value;
          const payload = {
            fullName: document.getElementById("s-name").value.trim(),
            email: document.getElementById("s-email").value.trim(),
            password: document.getElementById("s-pass").value,
            confirmPassword: document.getElementById("s-confirm").value,
            accountType
          };
          if (accountType === "ORGANIZATION") {
            payload.orgName = document.getElementById("s-org-name").value.trim();
            payload.orgType = document.getElementById("s-org-type").value;
            payload.city = document.getElementById("s-org-city").value.trim();
            payload.contactPhone = document.getElementById("s-org-phone").value.trim();
            payload.address = document.getElementById("s-org-address").value.trim();
            payload.orgDescription = document.getElementById("s-org-desc").value.trim();
            const docFile = document.getElementById("s-org-doc").files[0];
            if (docFile) {
              payload.docName = docFile.name;
              payload.docDataUrl = await KL.readFileAsDataUrl(docFile);
            }
          }
          const res = await KL.api("/api/auth/signup", {
            method: "POST",
            body: JSON.stringify(payload)
          });
          KL.state.user = res.user;
          KL.toast("Account created successfully!");
          KL.navigate(res.user.role === "ORGANIZATION" ? "org-portal" : "donor-portal");
        } catch (err) {
          errBox.textContent = err.message;
          errBox.hidden = false;
        }
      });
    }

    if (tab === "forgot") {
      document.getElementById("forgot-req-form").addEventListener("submit", async (e) => {
        e.preventDefault();
        const box = document.getElementById("fp-result");
        try {
          const res = await KL.api("/api/auth/forgot-password", {
            method: "POST",
            body: JSON.stringify({ email: document.getElementById("fp-email").value.trim() })
          });
          box.hidden = false;
          box.innerHTML = `${KL.esc(res.message)}${res.localResetCode ? `<br/><strong>Reset Code:</strong> <code>${KL.esc(res.localResetCode)}</code>` : ""}`;
        } catch (err) {
          KL.toast(err.message, true);
        }
      });
      document.getElementById("forgot-confirm-form").addEventListener("submit", async (e) => {
        e.preventDefault();
        try {
          const res = await KL.api("/api/auth/reset-password", {
            method: "POST",
            body: JSON.stringify({
              email: document.getElementById("fp-email").value.trim(),
              resetCode: document.getElementById("fp-code").value.trim(),
              newPassword: document.getElementById("fp-new").value,
              confirmPassword: document.getElementById("fp-confirm").value
            })
          });
          KL.toast(res.message);
          KL.navigate("auth", { authTab: "login" });
        } catch (err) {
          KL.toast(err.message, true);
        }
      });
    }
  }

  // ---------- MODALS & GLOBAL BINDINGS ----------

  KL.openItemModal = async (itemId) => {
    try {
      const res = await KL.api("/api/items/" + encodeURIComponent(itemId));
      const it = res.item;
      const u = KL.state.user;
      const photos = it.photos || [];
      const canRequest = u && u.role === "ORGANIZATION";

      KL.openModal(`
        <div style="display:flex;flex-direction:column;gap:16px;">
          <div style="display:flex;gap:10px;flex-wrap:wrap;">
            ${KL.renderStatusBadge(it.status)}
            <span class="badge badge-neutral">${KL.esc(it.category)}</span>
            ${it.isDemo ? `<span class="badge badge-demo">Sample Demo Listing</span>` : ""}
          </div>
          <h2 style="font-size:2rem;">${KL.esc(it.name)}</h2>
          <div style="display:grid;grid-template-columns:repeat(auto-fit,minmax(160px,1fr));gap:10px;">
            ${photos.map((p) => `<img src="${KL.esc(p)}" alt="${KL.esc(it.name)}" style="border-radius:12px;aspect-ratio:4/3;object-fit:cover;border:1px solid var(--border);" />`).join("")}
          </div>
          <p class="card-text">${KL.esc(it.description)}</p>
          <div class="meta-list" style="background:var(--bg);padding:14px;border-radius:12px;border:1px solid var(--border);">
            <div class="meta-row"><span>Quantity</span><strong>${KL.esc(it.quantity)}</strong></div>
            <div class="meta-row"><span>Condition</span><strong>${KL.esc(it.condition)}</strong></div>
            <div class="meta-row"><span>Pickup / Area</span><strong>${KL.esc(it.location)}</strong></div>
            <div class="meta-row"><span>Availability</span><strong>${KL.esc(it.availability)}</strong></div>
            <div class="meta-row"><span>Handover Preference</span><strong>${KL.esc(it.handoverMethod)}</strong></div>
            <div class="meta-row"><span>Shared By</span><strong>${KL.esc(it.donorName)} (Direct contact shared after acceptance)</strong></div>
          </div>

          ${it.isDemo ? `
            <div class="alert alert-warn">This is a clearly labelled sample listing for browsing preview. Verified organizations can request live listings posted by community donors.</div>
          ` : canRequest ? `
            <form id="item-req-form" style="display:flex;flex-direction:column;gap:12px;padding-top:8px;border-top:1px solid var(--border);">
              <strong style="color:var(--primary);">Request This Donation</strong>
              <div class="form-grid-2">
                <div class="field">
                  <label for="req-qty">Quantity Needed (max ${KL.esc(it.quantity)})</label>
                  <input class="input" id="req-qty" type="number" min="1" max="${KL.esc(it.quantity)}" value="${KL.esc(it.quantity)}" required />
                </div>
              </div>
              <div class="field">
                <label for="req-msg">Message to Donor</label>
                <textarea id="req-msg" required placeholder="Share briefly how your organization will put this item to use and preferred handover timing..."></textarea>
              </div>
              <button class="btn btn-primary" type="submit">Send Donation Request</button>
            </form>
          ` : `
            <div class="alert alert-info">
              ${u ? "Sign in with a verified Organization account to request donated items." : "Are you a registered NGO, orphanage, old age home, or shelter? Sign in or register your organization to request this item."}
            </div>
          `}

          <div style="display:flex;justify-content:space-between;align-items:center;">
            <button class="link-arrow" type="button" id="modal-report-item-btn">Report this listing</button>
            <button class="btn btn-outline btn-sm" type="button" onclick="KL.closeModal()">Close</button>
          </div>
        </div>
      `);

      const form = document.getElementById("item-req-form");
      if (form) {
        form.addEventListener("submit", async (e) => {
          e.preventDefault();
          try {
            await KL.api(`/api/items/${encodeURIComponent(it.id)}/request`, {
              method: "POST",
              body: JSON.stringify({
                quantityRequested: Number(document.getElementById("req-qty").value),
                message: document.getElementById("req-msg").value.trim()
              })
            });
            KL.toast("Donation request sent to the donor!");
            KL.closeModal();
            KL.navigate("org-portal");
          } catch (err) {
            KL.toast(err.message, true);
          }
        });
      }
      document.getElementById("modal-report-item-btn").addEventListener("click", () => {
        KL.openReportModal("item", it.id, it.name);
      });
    } catch (err) {
      KL.toast(err.message, true);
    }
  };

  KL.openOrgModal = async (orgId) => {
    try {
      const res = await KL.api("/api/organizations/" + encodeURIComponent(orgId));
      const o = res.organization;
      const needs = o.needs || [];
      KL.openModal(`
        <div style="display:flex;flex-direction:column;gap:16px;">
          <div style="display:flex;gap:8px;flex-wrap:wrap;">
            ${KL.renderOrgBadge(o.verificationStatus)}
            <span class="badge badge-neutral">${KL.esc(o.type)}</span>
            ${o.isDemo ? `<span class="badge badge-demo">Sample Demo Data</span>` : ""}
          </div>
          <h2 style="font-size:2rem;">${KL.esc(o.name)}</h2>
          <p class="card-text">${KL.esc(o.description)}</p>
          <div class="meta-list" style="background:var(--bg);padding:12px 14px;border-radius:10px;border:1px solid var(--border);">
            <div class="meta-row"><span>City</span><strong>${KL.esc(o.city)}</strong></div>
            <div class="meta-row"><span>Area / Address</span><strong>${KL.esc(o.address)}</strong></div>
          </div>
          <h3 style="font-size:1.35rem;">Current Item Needs (${needs.length})</h3>
          ${needs.length === 0 ? `<p class="card-text">No open needs listed currently.</p>` : needs.map((n) => `
            <div style="padding:14px;border:1px solid var(--border);border-radius:12px;background:var(--bg);">
              <div style="display:flex;justify-content:space-between;gap:8px;align-items:center;">
                <strong>${KL.esc(n.itemNeeded)} (Qty: ${KL.esc(n.quantity)})</strong>
                ${KL.renderStatusBadge(n.priority)}
              </div>
              <p class="card-text" style="margin-top:6px;">${KL.esc(n.description)}</p>
            </div>
          `).join("")}
          <div style="display:flex;justify-content:space-between;align-items:center;padding-top:8px;">
            <button class="btn btn-primary btn-sm" type="button" id="org-modal-donate-btn">Donate Items to Support</button>
            <button class="link-arrow" type="button" id="org-modal-report-btn">Report Organization</button>
          </div>
        </div>
      `);
      document.getElementById("org-modal-donate-btn").addEventListener("click", () => {
        KL.closeModal();
        if (KL.state.user && KL.state.user.role === "DONOR") KL.navigate("donor-portal");
        else KL.navigate("auth", { authTab: "signup", signupRole: "DONOR" });
      });
      document.getElementById("org-modal-report-btn").addEventListener("click", () => {
        KL.openReportModal("organization", o.id, o.name);
      });
    } catch (err) {
      KL.toast(err.message, true);
    }
  };

  KL.openReportModal = (targetType, targetId, label) => {
    if (!KL.state.user) {
      KL.toast("Please sign in to submit a trust & safety report.", true);
      KL.closeModal();
      KL.navigate("auth", { authTab: "login" });
      return;
    }
    KL.openModal(`
      <h2 style="font-size:1.75rem;margin-bottom:8px;">Report ${KL.esc(targetType)}</h2>
      <p class="card-text" style="margin-bottom:16px;">Flagging: <strong>${KL.esc(label)}</strong></p>
      <form id="report-form" style="display:flex;flex-direction:column;gap:14px;">
        <div class="field">
          <label for="rep-reason">Reason</label>
          <select id="rep-reason" required>
            <option value="Requesting money or payments">Requesting money or payments</option>
            <option value="Unsafe or prohibited item">Unsafe or prohibited item</option>
            <option value="Suspected misleading information">Suspected misleading information</option>
            <option value="Inappropriate content or behavior">Inappropriate content or behavior</option>
          </select>
        </div>
        <div class="field">
          <label for="rep-details">Details for Trust &amp; Safety Review</label>
          <textarea id="rep-details" required placeholder="Please describe what happened..."></textarea>
        </div>
        <button class="btn btn-danger" type="submit">Submit Safety Report</button>
      </form>
    `);
    document.getElementById("report-form").addEventListener("submit", async (e) => {
      e.preventDefault();
      try {
        const res = await KL.api("/api/reports", {
          method: "POST",
          body: JSON.stringify({
            targetType,
            targetId,
            reason: document.getElementById("rep-reason").value,
            details: document.getElementById("rep-details").value.trim()
          })
        });
        KL.toast(res.message);
        KL.closeModal();
      } catch (err) {
        KL.toast(err.message, true);
      }
    });
  };

  function bindDynamicNavButtons() {
    document.querySelectorAll("[data-nav]").forEach((el) => {
      el.addEventListener("click", (e) => {
        e.preventDefault();
        KL.navigate(el.dataset.nav);
      });
    });
    document.querySelectorAll("[data-browse-cat]").forEach((el) => {
      el.addEventListener("click", () => {
        KL.navigate("browse", { category: el.dataset.browseCat });
      });
    });
    document.querySelectorAll("[data-open-item]").forEach((el) => {
      el.addEventListener("click", () => KL.openItemModal(el.dataset.openItem));
    });
    document.querySelectorAll("[data-view-org]").forEach((el) => {
      el.addEventListener("click", () => KL.openOrgModal(el.dataset.viewOrg));
    });
    document.querySelectorAll("[data-report-id]").forEach((el) => {
      el.addEventListener("click", () => KL.openReportModal(el.dataset.reportTarget, el.dataset.reportId, el.dataset.reportLabel));
    });
  }

  // ---------- INIT ----------

  document.addEventListener("DOMContentLoaded", async () => {
    document.getElementById("modal-close").addEventListener("click", KL.closeModal);
    document.getElementById("modal-backdrop").addEventListener("click", (e) => {
      if (e.target.id === "modal-backdrop") KL.closeModal();
    });
    document.getElementById("mobile-menu-btn").addEventListener("click", () => {
      const d = document.getElementById("mobile-drawer");
      const open = d.hidden;
      d.hidden = !open;
      document.getElementById("mobile-menu-btn").setAttribute("aria-expanded", String(open));
    });

    document.querySelectorAll("header [data-nav], footer [data-nav]").forEach((el) => {
      el.addEventListener("click", (e) => {
        e.preventDefault();
        KL.navigate(el.dataset.nav);
      });
    });
    document.querySelectorAll("[data-signup-role]").forEach((el) => {
      el.addEventListener("click", (e) => {
        e.preventDefault();
        KL.navigate("auth", { authTab: "signup", signupRole: el.dataset.signupRole });
      });
    });
    document.querySelectorAll("[data-modal]").forEach((el) => {
      el.addEventListener("click", (e) => {
        e.preventDefault();
        if (KL.openInfoModal) KL.openInfoModal(el.dataset.modal);
      });
    });

    await KL.refreshUser();
    const initialHash = (window.location.hash || "#home").replace(/^#/, "");
    const validRoutes = new Set(["home", "browse", "how-it-works", "organizations", "needs", "trust-safety", "auth", "donor-portal", "org-portal", "admin"]);
    await KL.navigate(validRoutes.has(initialHash) ? initialHash : "home");
  });
})();
