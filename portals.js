/* KindLink Portals: Donor Portal, Receiver Organization Portal, Admin Panel, Notifications & Policy Modals */
(() => {
  const KL = (window.KL = window.KL || {});

  // ---------- NOTIFICATIONS & INFO MODALS ----------

  KL.openNotificationsModal = async () => {
    try {
      const res = await KL.api("/api/notifications");
      const list = res.notifications || [];
      KL.openModal(`
        <div style="display:flex;justify-content:space-between;align-items:center;gap:12px;margin-bottom:16px;">
          <h2 style="font-size:1.8rem;">Notifications</h2>
          ${list.length ? `<button class="btn btn-outline btn-sm" id="mark-all-read-btn" type="button">Mark All Read</button>` : ""}
        </div>
        ${list.length === 0 ? `<p class="card-text">No notifications yet.</p>` : `
          <div style="display:flex;flex-direction:column;gap:10px;">
            ${list.map((n) => `
              <div style="padding:12px 14px;border-radius:12px;border:1px solid var(--border);background:${n.read ? "var(--surface)" : "var(--surface-green)"};">
                <div style="display:flex;justify-content:space-between;gap:8px;">
                  <strong>${KL.esc(n.title)}</strong>
                  <small style="color:var(--ink-muted);">${new Date(n.createdAt).toLocaleString()}</small>
                </div>
                <p class="card-text" style="margin-top:4px;">${KL.esc(n.body)}</p>
              </div>
            `).join("")}
          </div>
        `}
      `);
      const btn = document.getElementById("mark-all-read-btn");
      if (btn) {
        btn.addEventListener("click", async () => {
          await KL.api("/api/notifications/read", { method: "POST" });
          await KL.refreshUser();
          KL.openNotificationsModal();
        });
      }
    } catch (err) {
      KL.toast(err.message, true);
    }
  };

  KL.openInfoModal = (kind) => {
    const content = {
      about: {
        title: "About KindLink",
        body: `<p class="card-text">KindLink is a physical goods sharing initiative built to ensure useful items — clothing, books, furniture, electronics, mobility aids, and essentials — reach verified NGOs, orphanages, old age homes, and community shelters with dignity.</p><p class="card-text" style="margin-top:10px;">We never process financial donations or fees. Every connection is transparent and item-focused.</p>`
      },
      contact: {
        title: "Contact KindLink",
        body: `<p class="card-text">For verification assistance, partnership inquiries, or trust &amp; safety escalations, reach our local coordination desk at <strong>care@kindlink.org</strong>.</p><p class="card-text" style="margin-top:10px;">To report a specific listing or organization directly, sign in and click <strong>Report</strong> on any card.</p>`
      },
      privacy: {
        title: "Privacy Policy",
        body: `<p class="card-text"><strong>Privacy-Conscious Contact Sharing:</strong> Donor emails and organization phone numbers are never displayed on public browse pages. Contact details are revealed only between the two parties after a donation request is explicitly accepted.</p><p class="card-text" style="margin-top:10px;"><strong>Verification Documents:</strong> Registration proofs uploaded by organizations are stored privately on the server and accessible only to the owning organization and verified platform administrators.</p>`
      },
      terms: {
        title: "Terms of Use",
        body: `<p class="card-text">1. Only clean, safe, legal, and usable physical items may be listed.<br/>2. Monetary requests, sales, fees, or payment links are strictly prohibited.<br/>3. Organizations must submit accurate registration details and wait for admin verification before requesting items.<br/>4. Handovers should occur safely in daytime public spots or official organization premises.</p>`
      },
      social: {
        title: "Community Channels",
        body: `<p class="card-text">KindLink is currently running in local community deployment mode. Follow neighborhood item drives and verified organization spotlights directly through the Organizations and Needs pages.</p>`
      }
    }[kind] || { title: "KindLink", body: "" };

    KL.openModal(`
      <h2 style="font-size:1.9rem;margin-bottom:12px;">${content.title}</h2>
      ${content.body}
      <div style="margin-top:20px;text-align:right;"><button class="btn btn-primary btn-sm" type="button" onclick="KL.closeModal()">Close</button></div>
    `);
  };

  // ---------- SHARED REQUEST CARD RENDERER ----------

  function renderRequestWorkflowCard(r, viewerRole) {
    const step1 = true;
    const step2 = r.status === "Accepted" || r.status === "Handover Scheduled" || r.status === "Completed";
    const step3 = r.status === "Handover Scheduled" || r.status === "Completed" || Boolean(r.handoverSpot);
    const step4 = Boolean(r.donorHandedOver) || r.status === "Completed";
    const step5 = r.status === "Completed";
    const isClosed = r.status === "Completed" || r.status === "Declined" || r.status === "Cancelled";
    const msgs = r.messages || [];

    return `
      <article class="panel" style="display:flex;flex-direction:column;gap:14px;">
        <div style="display:flex;justify-content:space-between;align-items:flex-start;gap:12px;flex-wrap:wrap;">
          <div style="display:flex;gap:14px;align-items:center;">
            <img src="${KL.esc(r.itemPhoto || "/assets/cat-other.svg")}" alt="${KL.esc(r.itemName)}" style="width:68px;height:68px;border-radius:12px;object-fit:cover;border:1px solid var(--border);" />
            <div>
              <h3 style="font-size:1.38rem;">${KL.esc(r.itemName)}</h3>
              <p class="card-text">
                ${viewerRole === "DONOR"
                  ? `Requested by <strong>${KL.esc(r.orgName)}</strong> (${KL.esc(r.orgVerificationStatus)})`
                  : `Shared by <strong>${KL.esc(r.donorName)}</strong>`}
                &bull; Qty: <strong>${KL.esc(r.quantityRequested)}</strong>
              </p>
            </div>
          </div>
          ${KL.renderStatusBadge(r.status)}
        </div>

        <div class="workflow-track">
          <span class="wf-step ${step1 ? "done" : ""}">1. Requested</span>
          <span class="wf-step ${step2 ? "done" : ""}">2. Accepted</span>
          <span class="wf-step ${step3 ? "done" : ""}">3. Handover Scheduled</span>
          <span class="wf-step ${step4 ? "done" : ""}">4. Handed Over</span>
          <span class="wf-step ${step5 ? "done" : ""}">5. Completed</span>
        </div>

        ${step2 ? `
          <div style="background:var(--surface-green);padding:12px 14px;border-radius:10px;font-size:0.86rem;">
            <strong>Coordination Details:</strong>
            ${viewerRole === "DONOR"
              ? `Org Contact: ${KL.esc(r.orgContactPhone || "N/A")} &bull; ${KL.esc(r.orgContactEmail || "")} &bull; Address: ${KL.esc(r.orgAddress || "")}`
              : `Donor Email: ${KL.esc(r.donorEmail || "Shared via thread below")}`}
            ${r.handoverSpot ? `<br/><strong>Scheduled Handover:</strong> ${KL.esc(r.handoverDate)} at <em>${KL.esc(r.handoverSpot)}</em>` : ""}
          </div>
        ` : ""}

        <div class="thread-box">
          ${msgs.length === 0 ? `<small style="color:var(--ink-muted);">No coordination messages yet.</small>` : msgs.map((m) => `
            <div class="thread-msg">
              <small><strong>${KL.esc(m.senderName)}</strong> (${KL.esc(m.senderRole)}) &bull; ${new Date(m.at).toLocaleString()}</small>
              <span>${KL.esc(m.text)}</span>
            </div>
          `).join("")}
        </div>

        ${!isClosed ? `
          <div style="display:flex;gap:8px;flex-wrap:wrap;align-items:center;">
            ${viewerRole === "DONOR" && r.status === "Pending" ? `
              <button class="btn btn-primary btn-sm" type="button" data-req-action="accept" data-req-id="${KL.esc(r.id)}">Accept Request</button>
              <button class="btn btn-danger btn-sm" type="button" data-req-action="decline" data-req-id="${KL.esc(r.id)}">Decline</button>
            ` : ""}
            ${(r.status === "Accepted" || r.status === "Handover Scheduled") ? `
              <button class="btn btn-outline btn-sm" type="button" data-req-schedule="${KL.esc(r.id)}">${r.handoverSpot ? "Update Handover" : "Schedule Handover"}</button>
            ` : ""}
            ${viewerRole === "DONOR" && (r.status === "Accepted" || r.status === "Handover Scheduled") && !r.donorHandedOver ? `
              <button class="btn btn-primary btn-sm" type="button" data-req-action="handed-over" data-req-id="${KL.esc(r.id)}">Mark Handed Over</button>
            ` : ""}
            ${viewerRole === "ORGANIZATION" && (r.status === "Accepted" || r.status === "Handover Scheduled") ? `
              <button class="btn btn-primary btn-sm" type="button" data-req-action="confirm-receipt" data-req-id="${KL.esc(r.id)}">Confirm Receipt &amp; Complete</button>
            ` : ""}
            <button class="btn btn-outline btn-sm" type="button" data-req-msg="${KL.esc(r.id)}">Send Note</button>
            <button class="btn btn-danger btn-sm" type="button" data-req-action="cancel" data-req-id="${KL.esc(r.id)}">Cancel</button>
          </div>
        ` : ""}
      </article>
    `;
  }

  function bindRequestActions(refreshFn) {
    document.querySelectorAll("[data-req-action]").forEach((btn) => {
      btn.addEventListener("click", async () => {
        const id = btn.dataset.reqId;
        const action = btn.dataset.reqAction;
        try {
          await KL.api(`/api/requests/${encodeURIComponent(id)}/${action}`, { method: "POST", body: "{}" });
          KL.toast("Request updated.");
          await KL.refreshUser();
          await refreshFn();
        } catch (err) {
          KL.toast(err.message, true);
        }
      });
    });

    document.querySelectorAll("[data-req-schedule]").forEach((btn) => {
      btn.addEventListener("click", () => {
        const id = btn.dataset.reqSchedule;
        KL.openModal(`
          <h2 style="font-size:1.75rem;margin-bottom:8px;">Schedule Safe Handover</h2>
          <p class="card-text" style="margin-bottom:16px;">Choose a daytime public meeting place or verified organization address.</p>
          <form id="sched-form" style="display:flex;flex-direction:column;gap:14px;">
            <div class="field"><label for="sc-date">Date &amp; Time Window</label><input class="input" id="sc-date" required placeholder="e.g. Saturday, Dec 5 at 11:00 AM" /></div>
            <div class="field"><label for="sc-spot">Safe Handover Location</label><input class="input" id="sc-spot" required placeholder="e.g. Organization Front Desk or City Library Gate" /></div>
            <div class="field"><label for="sc-notes">Notes (Optional)</label><textarea id="sc-notes" placeholder="Any landmarks or arrival instructions..."></textarea></div>
            <button class="btn btn-primary" type="submit">Save Schedule</button>
          </form>
        `);
        document.getElementById("sched-form").addEventListener("submit", async (e) => {
          e.preventDefault();
          try {
            await KL.api(`/api/requests/${encodeURIComponent(id)}/schedule`, {
              method: "POST",
              body: JSON.stringify({
                handoverDate: document.getElementById("sc-date").value.trim(),
                handoverSpot: document.getElementById("sc-spot").value.trim(),
                handoverNotes: document.getElementById("sc-notes").value.trim()
              })
            });
            KL.toast("Handover schedule saved!");
            KL.closeModal();
            await refreshFn();
          } catch (err) {
            KL.toast(err.message, true);
          }
        });
      });
    });

    document.querySelectorAll("[data-req-msg]").forEach((btn) => {
      btn.addEventListener("click", () => {
        const id = btn.dataset.reqMsg;
        KL.openModal(`
          <h2 style="font-size:1.7rem;margin-bottom:12px;">Send Handover Message</h2>
          <form id="msg-form" style="display:flex;flex-direction:column;gap:14px;">
            <div class="field"><label for="msg-text">Message</label><textarea id="msg-text" required placeholder="Coordinate timing, item pickup details, or questions..."></textarea></div>
            <button class="btn btn-primary" type="submit">Send Message</button>
          </form>
        `);
        document.getElementById("msg-form").addEventListener("submit", async (e) => {
          e.preventDefault();
          try {
            await KL.api(`/api/requests/${encodeURIComponent(id)}/message`, {
              method: "POST",
              body: JSON.stringify({ text: document.getElementById("msg-text").value.trim() })
            });
            KL.toast("Message sent.");
            KL.closeModal();
            await refreshFn();
          } catch (err) {
            KL.toast(err.message, true);
          }
        });
      });
    });
  }

  // ---------- DONOR PORTAL ----------

  let donorTab = "add";
  let uploadedPhotos = [];

  KL.renderDonorPortal = async () => {
    const u = KL.state.user;
    if (!u || (u.role !== "DONOR" && u.role !== "ADMIN")) {
      KL.navigate("auth", { authTab: "signup", signupRole: "DONOR" });
      return;
    }
    if (!KL.state.categories.length) {
      const catRes = await KL.api("/api/categories");
      KL.state.categories = catRes.categories || [];
    }
    const dash = await KL.api("/api/donor/dashboard");
    const items = dash.items || [];
    const requests = dash.requests || [];
    const sum = dash.summary || {};
    const activeItems = items.filter((i) => i.status !== "Completed");
    const historyItems = items.filter((i) => i.status === "Completed");
    const main = document.getElementById("main-content");

    main.innerHTML = `
      <section class="page-hero">
        <div class="container">
          <span class="eyebrow">Donor Portal</span>
          <h1>Welcome, ${KL.esc(u.fullName)}</h1>
          <p>List clean, usable items, respond to verified organizations, and track every handover through completion.</p>
        </div>
      </section>

      <section class="container portal-shell">
        <div class="portal-stats">
          <div class="stat-tile"><div class="val">${sum.activeListings || 0}</div><div class="lbl">Active Listings</div></div>
          <div class="stat-tile"><div class="val">${sum.pendingRequests || 0}</div><div class="lbl">Pending Requests</div></div>
          <div class="stat-tile"><div class="val">${requests.filter((r) => r.status === "Accepted" || r.status === "Handover Scheduled").length}</div><div class="lbl">Active Handovers</div></div>
          <div class="stat-tile"><div class="val">${sum.completedHandoffs || 0}</div><div class="lbl">Completed Donations</div></div>
        </div>

        <div class="tabs" style="margin-bottom:24px;">
          <button class="tab-btn ${donorTab === "add" ? "active" : ""}" type="button" data-dtab="add">+ Add Donation Item</button>
          <button class="tab-btn ${donorTab === "listings" ? "active" : ""}" type="button" data-dtab="listings">My Listings (${activeItems.length})</button>
          <button class="tab-btn ${donorTab === "requests" ? "active" : ""}" type="button" data-dtab="requests">Requests Received (${requests.length})</button>
          <button class="tab-btn ${donorTab === "history" ? "active" : ""}" type="button" data-dtab="history">Donation History (${historyItems.length})</button>
        </div>

        ${donorTab === "add" ? `
          <div class="panel">
            <h2 style="font-size:1.85rem;margin-bottom:6px;">List an Item for Donation</h2>
            <p class="card-text" style="margin-bottom:20px;">Upload clear photos and describe the item honestly so organizations can plan pickup or drop-off.</p>
            <form id="add-item-form" style="display:flex;flex-direction:column;gap:16px;">
              <div class="form-grid-2">
                <div class="field">
                  <label for="d-name">Item Name *</label>
                  <input class="input" id="d-name" required placeholder="e.g. Winter Woollen Blankets (Set of 4)" />
                </div>
                <div class="field">
                  <label for="d-cat">Category *</label>
                  <select id="d-cat" required>
                    ${KL.state.categories.map((c) => `<option value="${KL.esc(c.name)}">${KL.esc(c.name)}</option>`).join("")}
                  </select>
                </div>
              </div>

              <div class="form-grid-2">
                <div class="field">
                  <label for="d-qty">Quantity *</label>
                  <input class="input" id="d-qty" type="number" min="1" value="1" required />
                </div>
                <div class="field">
                  <label for="d-cond">Condition *</label>
                  <select id="d-cond" required>
                    <option value="New">New (Unopened / Tags on)</option>
                    <option value="Like New">Like New</option>
                    <option value="Good" selected>Good</option>
                    <option value="Usable">Usable</option>
                  </select>
                </div>
              </div>

              <div class="field">
                <label for="d-photos">Item Photos (Upload multiple PNG/JPG/WEBP images)</label>
                <input class="input" id="d-photos" type="file" accept="image/png,image/jpeg,image/webp" multiple />
                <div class="photo-upload-grid" id="photo-preview-grid"></div>
              </div>

              <div class="field">
                <label for="d-desc">Item Description *</label>
                <textarea id="d-desc" required placeholder="Include size, age suitability, working condition, or dimensions..."></textarea>
              </div>

              <div class="form-grid-2">
                <div class="field">
                  <label for="d-loc">Pickup Location / Area *</label>
                  <input class="input" id="d-loc" required placeholder="e.g. Bengaluru — Indiranagar" />
                </div>
                <div class="field">
                  <label for="d-avail">Availability *</label>
                  <input class="input" id="d-avail" required placeholder="e.g. Weekends 10am–5pm" />
                </div>
              </div>

              <div class="field">
                <label for="d-handover">Preferred Handover Method *</label>
                <select id="d-handover" required>
                  <option value="Public Community Spot">Meet at Public Community Spot</option>
                  <option value="Drop-off at Organization">I can Drop Off at Organization</option>
                  <option value="Pickup from Verified Address">Organization Pickup (shared after acceptance)</option>
                </select>
              </div>

              <div>
                <button class="btn btn-primary btn-lg" type="submit">Submit Donation</button>
              </div>
            </form>
          </div>
        ` : ""}

        ${donorTab === "listings" ? (
          activeItems.length === 0 ? `<div class="empty-state"><h3>No active listings</h3><p>Click "Add Donation Item" to share your first item.</p></div>`
          : `<div class="cards-grid-3">${activeItems.map((it) => `
              <article class="card">
                <div class="card-media">
                  <img src="${KL.esc((it.photos && it.photos[0]) || "/assets/cat-other.svg")}" alt="${KL.esc(it.name)}" />
                  <span class="badge-floating">${KL.renderStatusBadge(it.status)}</span>
                </div>
                <div class="card-body">
                  <span class="badge badge-neutral" style="align-self:flex-start;">${KL.esc(it.category)}</span>
                  <h3 class="card-title">${KL.esc(it.name)}</h3>
                  <div class="meta-list">
                    <div class="meta-row"><span>Qty / Condition</span><strong>${KL.esc(it.quantity)} &bull; ${KL.esc(it.condition)}</strong></div>
                    <div class="meta-row"><span>Location</span><strong>${KL.esc(it.location)}</strong></div>
                  </div>
                  <div class="card-footer">
                    <button class="btn btn-outline btn-sm" type="button" data-edit-item="${KL.esc(it.id)}">Edit</button>
                    <button class="btn btn-danger btn-sm" type="button" data-del-item="${KL.esc(it.id)}">Delete</button>
                  </div>
                </div>
              </article>
            `).join("")}</div>`
        ) : ""}

        ${donorTab === "requests" ? (
          requests.length === 0 ? `<div class="empty-state"><h3>No requests received yet</h3><p>When verified organizations request one of your items, you can review and coordinate here.</p></div>`
          : `<div style="display:flex;flex-direction:column;gap:18px;">${requests.map((r) => renderRequestWorkflowCard(r, "DONOR")).join("")}</div>`
        ) : ""}

        ${donorTab === "history" ? (
          historyItems.length === 0 ? `<div class="empty-state"><h3>No completed donations yet</h3><p>Completed handovers appear here once the recipient organization confirms receipt.</p></div>`
          : `<div class="cards-grid-3">${historyItems.map((it) => `
              <article class="card">
                <div class="card-media">
                  <img src="${KL.esc((it.photos && it.photos[0]) || "/assets/cat-other.svg")}" alt="${KL.esc(it.name)}" />
                  <span class="badge-floating">${KL.renderStatusBadge("Completed")}</span>
                </div>
                <div class="card-body">
                  <h3 class="card-title">${KL.esc(it.name)}</h3>
                  <p class="card-text">Qty: ${KL.esc(it.quantity)} &bull; ${KL.esc(it.category)}</p>
                </div>
              </article>
            `).join("")}</div>`
        ) : ""}
      </section>
    `;

    document.querySelectorAll("[data-dtab]").forEach((b) =>
      b.addEventListener("click", () => { donorTab = b.dataset.dtab; KL.renderDonorPortal(); })
    );

    if (donorTab === "add") {
      renderPhotoPreviews();
      document.getElementById("d-photos").addEventListener("change", async (e) => {
        for (const file of Array.from(e.target.files || [])) {
          try {
            const dataUrl = await KL.readFileAsDataUrl(file);
            const up = await KL.api("/api/uploads/image", { method: "POST", body: JSON.stringify({ dataUrl }) });
            uploadedPhotos.push(up.url);
            renderPhotoPreviews();
          } catch (err) {
            KL.toast(err.message, true);
          }
        }
        e.target.value = "";
      });

      document.getElementById("add-item-form").addEventListener("submit", async (e) => {
        e.preventDefault();
        try {
          await KL.api("/api/donor/items", {
            method: "POST",
            body: JSON.stringify({
              name: document.getElementById("d-name").value.trim(),
              category: document.getElementById("d-cat").value,
              quantity: Number(document.getElementById("d-qty").value),
              condition: document.getElementById("d-cond").value,
              description: document.getElementById("d-desc").value.trim(),
              location: document.getElementById("d-loc").value.trim(),
              availability: document.getElementById("d-avail").value.trim(),
              handoverMethod: document.getElementById("d-handover").value,
              photos: uploadedPhotos
            })
          });
          uploadedPhotos = [];
          donorTab = "listings";
          KL.toast("Donation item listed!");
          KL.renderDonorPortal();
        } catch (err) {
          KL.toast(err.message, true);
        }
      });
    }

    document.querySelectorAll("[data-del-item]").forEach((btn) =>
      btn.addEventListener("click", async () => {
        try {
          await KL.api(`/api/donor/items/${encodeURIComponent(btn.dataset.delItem)}`, { method: "DELETE" });
          KL.toast("Listing deleted.");
          KL.renderDonorPortal();
        } catch (err) {
          KL.toast(err.message, true);
        }
      })
    );

    document.querySelectorAll("[data-edit-item]").forEach((btn) => {
      btn.addEventListener("click", () => {
        const it = items.find((x) => x.id === btn.dataset.editItem);
        if (!it) return;
        KL.openModal(`
          <h2 style="font-size:1.8rem;margin-bottom:14px;">Edit Donation Listing</h2>
          <form id="edit-item-form" style="display:flex;flex-direction:column;gap:14px;">
            <div class="field"><label for="ei-name">Item Name</label><input class="input" id="ei-name" value="${KL.esc(it.name)}" required /></div>
            <div class="form-grid-2">
              <div class="field"><label for="ei-qty">Quantity</label><input class="input" id="ei-qty" type="number" min="1" value="${KL.esc(it.quantity)}" required /></div>
              <div class="field"><label for="ei-cond">Condition</label>
                <select id="ei-cond">${["New", "Like New", "Good", "Usable"].map((c) => `<option ${it.condition === c ? "selected" : ""}>${c}</option>`).join("")}</select>
              </div>
            </div>
            <div class="field"><label for="ei-loc">Location</label><input class="input" id="ei-loc" value="${KL.esc(it.location)}" required /></div>
            <div class="field"><label for="ei-avail">Availability</label><input class="input" id="ei-avail" value="${KL.esc(it.availability)}" required /></div>
            <div class="field"><label for="ei-desc">Description</label><textarea id="ei-desc" required>${KL.esc(it.description)}</textarea></div>
            <button class="btn btn-primary" type="submit">Save Changes</button>
          </form>
        `);
        document.getElementById("edit-item-form").addEventListener("submit", async (e) => {
          e.preventDefault();
          try {
            await KL.api(`/api/donor/items/${encodeURIComponent(it.id)}`, {
              method: "PUT",
              body: JSON.stringify({
                name: document.getElementById("ei-name").value.trim(),
                quantity: Number(document.getElementById("ei-qty").value),
                condition: document.getElementById("ei-cond").value,
                location: document.getElementById("ei-loc").value.trim(),
                availability: document.getElementById("ei-avail").value.trim(),
                description: document.getElementById("ei-desc").value.trim()
              })
            });
            KL.toast("Listing updated.");
            KL.closeModal();
            KL.renderDonorPortal();
          } catch (err) {
            KL.toast(err.message, true);
          }
        });
      });
    });

    bindRequestActions(KL.renderDonorPortal);
  };

  function renderPhotoPreviews() {
    const grid = document.getElementById("photo-preview-grid");
    if (!grid) return;
    grid.innerHTML = uploadedPhotos.map((u, idx) => `
      <div class="photo-thumb">
        <img src="${KL.esc(u)}" alt="Uploaded preview ${idx + 1}" />
        <button type="button" data-rm-photo="${idx}" aria-label="Remove photo">&times;</button>
      </div>
    `).join("");
    grid.querySelectorAll("[data-rm-photo]").forEach((b) =>
      b.addEventListener("click", () => {
        uploadedPhotos.splice(Number(b.dataset.rmPhoto), 1);
        renderPhotoPreviews();
      })
    );
  }

  // ---------- RECEIVER ORGANIZATION PORTAL ----------

  let orgTab = "requests";

  KL.renderOrgPortal = async () => {
    const u = KL.state.user;
    if (!u || (u.role !== "ORGANIZATION" && u.role !== "ADMIN")) {
      KL.navigate("auth", { authTab: "signup", signupRole: "ORGANIZATION" });
      return;
    }
    if (!KL.state.categories.length) {
      const catRes = await KL.api("/api/categories");
      KL.state.categories = catRes.categories || [];
    }
    const dash = await KL.api("/api/org/dashboard");
    const org = dash.organization;
    const requests = dash.requests || [];
    const needs = dash.needs || [];
    const main = document.getElementById("main-content");

    if (!org) {
      main.innerHTML = `<div class="container section-sm"><div class="alert alert-info">Organization profile is linked to organization accounts. Use Admin Panel for platform oversight.</div></div>`;
      return;
    }

    const activeReqs = requests.filter((r) => ["Pending", "Accepted", "Handover Scheduled"].includes(r.status));
    const completedReqs = requests.filter((r) => r.status === "Completed");

    main.innerHTML = `
      <section class="page-hero">
        <div class="container">
          <div style="display:flex;gap:10px;align-items:center;flex-wrap:wrap;">
            ${KL.renderOrgBadge(org.verificationStatus)}
            <span class="badge badge-neutral">${KL.esc(org.type)} &bull; ${KL.esc(org.city)}</span>
          </div>
          <h1>${KL.esc(org.name)}</h1>
          <p>${KL.esc(org.description)}</p>
        </div>
      </section>

      <section class="container portal-shell">
        ${org.verificationStatus !== "Verified" ? `
          <div class="alert alert-warn">
            <strong>Verification Status: ${KL.esc(org.verificationStatus)}</strong> — ${KL.esc(org.verificationNote || "Your organization is under review.")}
            Only verified organizations can submit item requests. You may upload supporting proof under the Profile &amp; Verification tab.
          </div>
        ` : ""}

        <div class="portal-stats">
          <div class="stat-tile"><div class="val">${activeReqs.length}</div><div class="lbl">Active Requests</div></div>
          <div class="stat-tile"><div class="val">${requests.filter((r) => r.status === "Accepted" || r.status === "Handover Scheduled").length}</div><div class="lbl">Accepted / Scheduled</div></div>
          <div class="stat-tile"><div class="val">${completedReqs.length}</div><div class="lbl">Items Received</div></div>
          <div class="stat-tile"><div class="val">${needs.filter((n) => n.status === "Open").length}</div><div class="lbl">Open Needs Published</div></div>
        </div>

        <div style="display:flex;justify-content:space-between;align-items:center;gap:12px;flex-wrap:wrap;margin-bottom:22px;">
          <div class="tabs">
            <button class="tab-btn ${orgTab === "requests" ? "active" : ""}" type="button" data-otab="requests">My Requests (${requests.length})</button>
            <button class="tab-btn ${orgTab === "needs" ? "active" : ""}" type="button" data-otab="needs">Our Needs (${needs.length})</button>
            <button class="tab-btn ${orgTab === "profile" ? "active" : ""}" type="button" data-otab="profile">Profile &amp; Verification</button>
          </div>
          <button class="btn btn-primary btn-sm" type="button" id="org-browse-btn">Browse Available Donations</button>
        </div>

        ${orgTab === "requests" ? (
          requests.length === 0 ? `<div class="empty-state"><h3>No donation requests sent yet</h3><p>Browse available donor listings to request items your community needs.</p></div>`
          : `<div style="display:flex;flex-direction:column;gap:18px;">${requests.map((r) => renderRequestWorkflowCard(r, "ORGANIZATION")).join("")}</div>`
        ) : ""}

        ${orgTab === "needs" ? `
          <div class="cards-grid-2" style="align-items:start;">
            <div class="panel">
              <h2 style="font-size:1.7rem;margin-bottom:14px;">Publish an Organization Need</h2>
              <form id="add-need-form" style="display:flex;flex-direction:column;gap:14px;">
                <div class="field"><label for="n-item">Item Needed *</label><input class="input" id="n-item" required placeholder="e.g. School backpacks &amp; notebooks" /></div>
                <div class="form-grid-2">
                  <div class="field"><label for="n-cat">Category</label>
                    <select id="n-cat">${KL.state.categories.map((c) => `<option>${KL.esc(c.name)}</option>`).join("")}</select>
                  </div>
                  <div class="field"><label for="n-qty">Quantity Required</label><input class="input" id="n-qty" type="number" min="1" value="10" required /></div>
                </div>
                <div class="form-grid-2">
                  <div class="field"><label for="n-prio">Priority</label>
                    <select id="n-prio"><option>Urgent</option><option>High</option><option selected>Medium</option><option>Standard</option></select>
                  </div>
                  <div class="field"><label for="n-dead">Target Deadline (Optional)</label><input class="input" id="n-dead" type="date" /></div>
                </div>
                <div class="field"><label for="n-desc">Why It's Needed *</label><textarea id="n-desc" required placeholder="Explain who will use these items..."></textarea></div>
                <button class="btn btn-primary" type="submit">Publish Need</button>
              </form>
            </div>

            <div style="display:flex;flex-direction:column;gap:14px;">
              ${needs.length === 0 ? `<div class="empty-state"><h3>No needs published</h3><p>Use the form to publish items your organization currently needs.</p></div>` : needs.map((n) => `
                <article class="panel">
                  <div style="display:flex;justify-content:space-between;gap:8px;align-items:center;">
                    <strong>${KL.esc(n.itemNeeded)} (Qty: ${KL.esc(n.quantity)})</strong>
                    <div style="display:flex;gap:6px;">${KL.renderStatusBadge(n.priority)} ${KL.renderStatusBadge(n.status)}</div>
                  </div>
                  <p class="card-text" style="margin:8px 0;">${KL.esc(n.description)}</p>
                  <div style="display:flex;gap:8px;flex-wrap:wrap;">
                    ${n.status === "Open" ? `<button class="btn btn-outline btn-sm" type="button" data-need-fulfill="${KL.esc(n.id)}">Mark Fulfilled</button>` : ""}
                    <button class="btn btn-danger btn-sm" type="button" data-need-del="${KL.esc(n.id)}">Remove</button>
                  </div>
                </article>
              `).join("")}
            </div>
          </div>
        ` : ""}

        ${orgTab === "profile" ? `
          <div class="cards-grid-2" style="align-items:start;">
            <div class="panel">
              <h2 style="font-size:1.7rem;margin-bottom:14px;">Update Organization Profile</h2>
              <form id="org-profile-form" style="display:flex;flex-direction:column;gap:14px;">
                <div class="field"><label for="op-name">Organization Name</label><input class="input" id="op-name" value="${KL.esc(org.name)}" required /></div>
                <div class="form-grid-2">
                  <div class="field"><label for="op-type">Type</label>
                    <select id="op-type">${["NGO", "Orphanage", "Old Age Home", "Shelter", "Community Centre", "Educational Institution", "Other"].map((t) => `<option ${org.type === t ? "selected" : ""}>${t}</option>`).join("")}</select>
                  </div>
                  <div class="field"><label for="op-city">City</label><input class="input" id="op-city" value="${KL.esc(org.city)}" required /></div>
                </div>
                <div class="field"><label for="op-phone">Contact Phone</label><input class="input" id="op-phone" value="${KL.esc(org.contactPhone)}" required /></div>
                <div class="field"><label for="op-addr">Address</label><input class="input" id="op-addr" value="${KL.esc(org.address)}" required /></div>
                <div class="field"><label for="op-desc">Description</label><textarea id="op-desc" required>${KL.esc(org.description)}</textarea></div>
                <button class="btn btn-primary" type="submit">Save Profile</button>
              </form>
            </div>

            <div class="panel">
              <h2 style="font-size:1.7rem;margin-bottom:10px;">Verification Documents</h2>
              <p class="card-text" style="margin-bottom:14px;">Uploaded documents are stored privately and reviewed only by KindLink administrators.</p>
              <div style="display:flex;flex-direction:column;gap:8px;margin-bottom:16px;">
                ${(org.docIds || []).length === 0 ? `<p class="card-text">No documents uploaded yet.</p>` : (org.docIds || []).map((d) => `
                  <div style="display:flex;justify-content:space-between;align-items:center;padding:10px;border:1px solid var(--border);border-radius:10px;">
                    <span>${KL.esc(d.originalName)}</span>
                    <a class="link-arrow" href="/api/docs/${KL.esc(d.id)}" target="_blank" rel="noopener">View Secure Doc &rarr;</a>
                  </div>
                `).join("")}
              </div>
              <form id="org-doc-form" style="display:flex;flex-direction:column;gap:12px;">
                <div class="field"><label for="op-doc-file">Upload New Supporting Document (PDF/PNG/JPG)</label><input class="input" id="op-doc-file" type="file" accept=".pdf,image/png,image/jpeg" required /></div>
                <button class="btn btn-outline" type="submit">Upload Document</button>
              </form>
            </div>
          </div>
        ` : ""}
      </section>
    `;

    document.querySelectorAll("[data-otab]").forEach((b) =>
      b.addEventListener("click", () => { orgTab = b.dataset.otab; KL.renderOrgPortal(); })
    );
    document.getElementById("org-browse-btn").addEventListener("click", () => KL.navigate("browse"));

    if (orgTab === "needs") {
      document.getElementById("add-need-form").addEventListener("submit", async (e) => {
        e.preventDefault();
        try {
          await KL.api("/api/org/needs", {
            method: "POST",
            body: JSON.stringify({
              itemNeeded: document.getElementById("n-item").value.trim(),
              category: document.getElementById("n-cat").value,
              quantity: Number(document.getElementById("n-qty").value),
              priority: document.getElementById("n-prio").value,
              deadline: document.getElementById("n-dead").value,
              description: document.getElementById("n-desc").value.trim()
            })
          });
          KL.toast("Need published!");
          KL.renderOrgPortal();
        } catch (err) {
          KL.toast(err.message, true);
        }
      });
      document.querySelectorAll("[data-need-fulfill]").forEach((b) =>
        b.addEventListener("click", async () => {
          await KL.api(`/api/org/needs/${encodeURIComponent(b.dataset.needFulfill)}`, { method: "PUT", body: JSON.stringify({ status: "Fulfilled" }) });
          KL.toast("Marked as fulfilled.");
          KL.renderOrgPortal();
        })
      );
      document.querySelectorAll("[data-need-del]").forEach((b) =>
        b.addEventListener("click", async () => {
          await KL.api(`/api/org/needs/${encodeURIComponent(b.dataset.needDel)}`, { method: "DELETE" });
          KL.toast("Need removed.");
          KL.renderOrgPortal();
        })
      );
    }

    if (orgTab === "profile") {
      document.getElementById("org-profile-form").addEventListener("submit", async (e) => {
        e.preventDefault();
        try {
          await KL.api("/api/org/profile", {
            method: "PUT",
            body: JSON.stringify({
              name: document.getElementById("op-name").value.trim(),
              type: document.getElementById("op-type").value,
              city: document.getElementById("op-city").value.trim(),
              contactPhone: document.getElementById("op-phone").value.trim(),
              address: document.getElementById("op-addr").value.trim(),
              description: document.getElementById("op-desc").value.trim()
            })
          });
          KL.toast("Organization profile updated.");
          KL.renderOrgPortal();
        } catch (err) {
          KL.toast(err.message, true);
        }
      });
      document.getElementById("org-doc-form").addEventListener("submit", async (e) => {
        e.preventDefault();
        try {
          const f = document.getElementById("op-doc-file").files[0];
          const dataUrl = await KL.readFileAsDataUrl(f);
          await KL.api("/api/uploads/doc", { method: "POST", body: JSON.stringify({ fileName: f.name, dataUrl }) });
          KL.toast("Verification document uploaded.");
          KL.renderOrgPortal();
        } catch (err) {
          KL.toast(err.message, true);
        }
      });
    }

    bindRequestActions(KL.renderOrgPortal);
  };

  // ---------- ADMIN PANEL ----------

  let adminTab = "orgs";

  KL.renderAdminPortal = async () => {
    const u = KL.state.user;
    if (!u || u.role !== "ADMIN") {
      KL.navigate("auth", { authTab: "login" });
      return;
    }
    const data = await KL.api("/api/admin/overview");
    const imp = data.impact || {};
    const orgs = (data.organizations || []).filter((o) => !o.isDemo);
    const items = (data.items || []).filter((i) => !i.isDemo);
    const requests = data.requests || [];
    const reports = data.reports || [];
    const users = data.users || [];
    const categories = data.categories || [];
    const pendingOrgs = orgs.filter((o) => o.verificationStatus === "Pending").length;
    const openReports = reports.filter((r) => r.status === "Open").length;

    const main = document.getElementById("main-content");
    main.innerHTML = `
      <section class="page-hero">
        <div class="container">
          <span class="eyebrow">Administration &amp; Trust Oversight</span>
          <h1>KindLink Admin Panel</h1>
          <p>Review organization applications, inspect verification documents, moderate listings, resolve reports, and manage platform categories.</p>
        </div>
      </section>

      <section class="container portal-shell">
        <div class="portal-stats">
          <div class="stat-tile"><div class="val">${pendingOrgs}</div><div class="lbl">Pending Org Applications</div></div>
          <div class="stat-tile"><div class="val">${imp.organizationsConnected || 0}</div><div class="lbl">Verified Live Orgs</div></div>
          <div class="stat-tile"><div class="val">${imp.successfulHandoffs || 0}</div><div class="lbl">Completed Handovers</div></div>
          <div class="stat-tile"><div class="val">${openReports}</div><div class="lbl">Open Safety Reports</div></div>
        </div>

        <div class="tabs" style="margin-bottom:24px;">
          <button class="tab-btn ${adminTab === "orgs" ? "active" : ""}" type="button" data-atab="orgs">Organizations (${orgs.length})</button>
          <button class="tab-btn ${adminTab === "items" ? "active" : ""}" type="button" data-atab="items">Listings (${items.length})</button>
          <button class="tab-btn ${adminTab === "requests" ? "active" : ""}" type="button" data-atab="requests">Requests &amp; Handovers (${requests.length})</button>
          <button class="tab-btn ${adminTab === "reports" ? "active" : ""}" type="button" data-atab="reports">Safety Reports (${reports.length})</button>
          <button class="tab-btn ${adminTab === "users" ? "active" : ""}" type="button" data-atab="users">Users (${users.length})</button>
          <button class="tab-btn ${adminTab === "categories" ? "active" : ""}" type="button" data-atab="categories">Categories (${categories.length})</button>
        </div>

        ${adminTab === "orgs" ? (
          orgs.length === 0 ? `<div class="empty-state"><h3>No live organization applications yet</h3><p>Registered organizations (excluding sample demo cards) will appear here for document review and verification.</p></div>`
          : `<div style="display:flex;flex-direction:column;gap:16px;">${orgs.map((o) => `
              <div class="panel">
                <div style="display:flex;justify-content:space-between;align-items:flex-start;gap:12px;flex-wrap:wrap;">
                  <div>
                    <h3 style="font-size:1.5rem;">${KL.esc(o.name)}</h3>
                    <p class="card-text">${KL.esc(o.type)} &bull; ${KL.esc(o.city)} &bull; ${KL.esc(o.contactEmail)} &bull; ${KL.esc(o.contactPhone)}</p>
                    <p class="card-text" style="margin-top:6px;">${KL.esc(o.description)}</p>
                  </div>
                  ${KL.renderOrgBadge(o.verificationStatus)}
                </div>
                <div style="margin:12px 0;display:flex;gap:10px;flex-wrap:wrap;">
                  ${(o.docIds || []).length === 0 ? `<span class="badge badge-neutral">No documents attached</span>` : (o.docIds || []).map((d) => `
                    <a class="btn btn-outline btn-sm" href="/api/docs/${KL.esc(d.id)}" target="_blank" rel="noopener">Inspect Doc: ${KL.esc(d.originalName)}</a>
                  `).join("")}
                </div>
                <div style="display:flex;gap:10px;flex-wrap:wrap;">
                  <button class="btn btn-primary btn-sm" type="button" data-org-review="verify" data-org-id="${KL.esc(o.id)}">Verify Organization</button>
                  <button class="btn btn-danger btn-sm" type="button" data-org-review="reject" data-org-id="${KL.esc(o.id)}">Reject Application</button>
                </div>
              </div>
            `).join("")}</div>`
        ) : ""}

        ${adminTab === "items" ? (
          items.length === 0 ? `<div class="empty-state"><h3>No live donor listings yet</h3><p>Real donor listings appear here for moderation.</p></div>`
          : `<div class="panel table-wrap"><table class="data-table"><thead><tr><th>Item</th><th>Donor</th><th>Category</th><th>Status</th><th>Action</th></tr></thead><tbody>
              ${items.map((it) => `<tr>
                <td><strong>${KL.esc(it.name)}</strong><br/><small>${KL.esc(it.location)}</small></td>
                <td>${KL.esc(it.donorName)}</td>
                <td>${KL.esc(it.category)}</td>
                <td>${KL.renderStatusBadge(it.status)}</td>
                <td>${it.status === "Removed"
                  ? `<button class="btn btn-outline btn-sm" type="button" data-mod-item="restore" data-id="${KL.esc(it.id)}">Restore</button>`
                  : `<button class="btn btn-danger btn-sm" type="button" data-mod-item="remove" data-id="${KL.esc(it.id)}">Remove</button>`}</td>
              </tr>`).join("")}
            </tbody></table></div>`
        ) : ""}

        ${adminTab === "requests" ? (
          requests.length === 0 ? `<div class="empty-state"><h3>No donation requests yet</h3><p>All active and completed handover workflows appear here.</p></div>`
          : `<div class="panel table-wrap"><table class="data-table"><thead><tr><th>Item</th><th>Donor</th><th>Organization</th><th>Status</th><th>Handover</th></tr></thead><tbody>
              ${requests.map((r) => `<tr>
                <td><strong>${KL.esc(r.itemName)}</strong> (Qty ${KL.esc(r.quantityRequested)})</td>
                <td>${KL.esc(r.donorName)}</td>
                <td>${KL.esc(r.orgName)}</td>
                <td>${KL.renderStatusBadge(r.status)}</td>
                <td>${KL.esc(r.handoverSpot || "Not scheduled yet")}</td>
              </tr>`).join("")}
            </tbody></table></div>`
        ) : ""}

        ${adminTab === "reports" ? (
          reports.length === 0 ? `<div class="empty-state"><h3>No safety reports</h3><p>Flagged listings or organizations appear here for review.</p></div>`
          : `<div class="panel table-wrap"><table class="data-table"><thead><tr><th>Target</th><th>Reason</th><th>Reporter</th><th>Status</th><th>Action</th></tr></thead><tbody>
              ${reports.map((r) => `<tr>
                <td><strong>${KL.esc(r.targetLabel)}</strong> (${KL.esc(r.targetType)})<br/><small>${KL.esc(r.details)}</small></td>
                <td>${KL.esc(r.reason)}</td>
                <td>${KL.esc(r.reporterName)}</td>
                <td>${KL.renderStatusBadge(r.status)}</td>
                <td>${r.status === "Open" ? `
                  <div style="display:flex;gap:6px;">
                    <button class="btn btn-primary btn-sm" type="button" data-rep-res="Resolved" data-id="${KL.esc(r.id)}">Resolve</button>
                    <button class="btn btn-outline btn-sm" type="button" data-rep-res="Dismissed" data-id="${KL.esc(r.id)}">Dismiss</button>
                  </div>
                ` : KL.esc(r.adminNote || "Reviewed")}</td>
              </tr>`).join("")}
            </tbody></table></div>`
        ) : ""}

        ${adminTab === "users" ? `
          <div class="panel table-wrap"><table class="data-table"><thead><tr><th>Name</th><th>Email</th><th>Role</th><th>Status</th><th>Action</th></tr></thead><tbody>
            ${users.map((usr) => `<tr>
              <td><strong>${KL.esc(usr.fullName)}</strong></td>
              <td>${KL.esc(usr.email)}</td>
              <td><span class="badge badge-neutral">${KL.esc(usr.role)}</span></td>
              <td>${KL.renderStatusBadge(usr.status)}</td>
              <td>${usr.id === u.id ? `<small>Current Admin</small>` : usr.status === "suspended"
                ? `<button class="btn btn-outline btn-sm" type="button" data-user-st="active" data-id="${KL.esc(usr.id)}">Activate</button>`
                : `<button class="btn btn-danger btn-sm" type="button" data-user-st="suspended" data-id="${KL.esc(usr.id)}">Suspend</button>`}</td>
            </tr>`).join("")}
          </tbody></table></div>
        ` : ""}

        ${adminTab === "categories" ? `
          <div class="cards-grid-2" style="align-items:start;">
            <div class="panel">
              <h3 style="font-size:1.5rem;margin-bottom:12px;">Add Category</h3>
              <form id="add-cat-form" style="display:flex;flex-direction:column;gap:12px;">
                <div class="field"><label for="ac-name">Category Name</label><input class="input" id="ac-name" required /></div>
                <div class="field"><label for="ac-desc">Description</label><textarea id="ac-desc" required></textarea></div>
                <button class="btn btn-primary" type="submit">Add Category</button>
              </form>
            </div>
            <div class="panel table-wrap"><table class="data-table"><thead><tr><th>Category</th><th>Action</th></tr></thead><tbody>
              ${categories.map((c) => `<tr>
                <td><strong>${KL.esc(c.name)}</strong><br/><small>${KL.esc(c.description)}</small></td>
                <td><button class="btn btn-danger btn-sm" type="button" data-del-cat="${KL.esc(c.id)}">Delete</button></td>
              </tr>`).join("")}
            </tbody></table></div>
          </div>
        ` : ""}
      </section>
    `;

    document.querySelectorAll("[data-atab]").forEach((b) =>
      b.addEventListener("click", () => { adminTab = b.dataset.atab; KL.renderAdminPortal(); })
    );
    document.querySelectorAll("[data-org-review]").forEach((b) =>
      b.addEventListener("click", async () => {
        try {
          await KL.api(`/api/admin/organizations/${encodeURIComponent(b.dataset.orgId)}/review`, {
            method: "POST",
            body: JSON.stringify({ decision: b.dataset.orgReview })
          });
          KL.toast("Organization review saved.");
          KL.renderAdminPortal();
        } catch (err) { KL.toast(err.message, true); }
      })
    );
    document.querySelectorAll("[data-mod-item]").forEach((b) =>
      b.addEventListener("click", async () => {
        await KL.api(`/api/admin/items/${encodeURIComponent(b.dataset.id)}/moderate`, {
          method: "POST",
          body: JSON.stringify({ action: b.dataset.modItem })
        });
        KL.toast("Listing updated.");
        KL.renderAdminPortal();
      })
    );
    document.querySelectorAll("[data-rep-res]").forEach((b) =>
      b.addEventListener("click", async () => {
        await KL.api(`/api/admin/reports/${encodeURIComponent(b.dataset.id)}/resolve`, {
          method: "POST",
          body: JSON.stringify({ status: b.dataset.repRes })
        });
        KL.toast("Report updated.");
        KL.renderAdminPortal();
      })
    );
    document.querySelectorAll("[data-user-st]").forEach((b) =>
      b.addEventListener("click", async () => {
        try {
          await KL.api(`/api/admin/users/${encodeURIComponent(b.dataset.id)}/status`, {
            method: "POST",
            body: JSON.stringify({ status: b.dataset.userSt })
          });
          KL.toast("User status updated.");
          KL.renderAdminPortal();
        } catch (err) { KL.toast(err.message, true); }
      })
    );
    const catForm = document.getElementById("add-cat-form");
    if (catForm) {
      catForm.addEventListener("submit", async (e) => {
        e.preventDefault();
        await KL.api("/api/admin/categories", {
          method: "POST",
          body: JSON.stringify({
            name: document.getElementById("ac-name").value.trim(),
            description: document.getElementById("ac-desc").value.trim()
          })
        });
        KL.toast("Category added.");
        KL.renderAdminPortal();
      });
    }
    document.querySelectorAll("[data-del-cat]").forEach((b) =>
      b.addEventListener("click", async () => {
        await KL.api(`/api/admin/categories/${encodeURIComponent(b.dataset.delCat)}`, { method: "DELETE" });
        KL.toast("Category removed.");
        KL.renderAdminPortal();
      })
    );
  };
})();
