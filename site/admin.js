(function () {
  var TOKEN_KEY = "hmod_admin_token";
  var API_KEY = "hmod_admin_api";
  var $ = function (id) { return document.getElementById(id); };

  function defaultApi() {
    return (window.API_BASE || "").replace(/\/+$/, "");
  }

  function getApi() {
    return (($("apiBase").value || defaultApi()).trim()).replace(/\/+$/, "");
  }

  function getToken() {
    return localStorage.getItem(TOKEN_KEY) || "";
  }

  function setFlash(id, text, isError) {
    var el = $(id);
    el.textContent = text || "";
    el.className = "flash " + (isError ? "flash-err" : "flash-ok");
    el.style.display = text ? "block" : "none";
  }

  function showLogin() {
    $("loginBox").style.display = "block";
    $("panel").style.display = "none";
  }

  function showPanel() {
    $("loginBox").style.display = "none";
    $("panel").style.display = "block";
  }

  function logout(silent) {
    localStorage.removeItem(TOKEN_KEY);
    showLogin();
    if (silent) setFlash("loginStatus", "⚠️ Требуется войти заново", true);
    else setFlash("loginStatus", "", false);
  }

  function api(path, options) {
    options = options || {};
    var headers = Object.assign({ "Content-Type": "application/json" }, options.headers || {});
    var token = getToken();
    if (token) headers["Authorization"] = "Bearer " + token;
    return fetch(getApi() + path, Object.assign({}, options, { headers: headers }))
      .then(function (resp) {
        return resp.text().then(function (text) {
          var data = null;
          try { data = JSON.parse(text); } catch (e) { data = null; }
          if (!resp.ok) {
            if (resp.status === 401 || resp.status === 403) logout(true);
            var code = data && data.error ? data.error : "HTTP " + resp.status;
            throw new Error(code);
          }
          return data || {};
        });
      });
  }

  function el(tag, cls, text) {
    var e = document.createElement(tag);
    if (cls) e.className = cls;
    if (text !== undefined && text !== null) e.textContent = text;
    return e;
  }

  function kindTitle(kinds, kind) {
    return kinds && kinds[kind] ? kinds[kind].title : kind;
  }

  function statusBadge(status) {
    if (status === "new") return el("span", "status status-new", "⏳ Новая");
    if (status === "approved") return el("span", "status status-ok", "✅ Одобрена");
    return el("span", "status status-err", "❌ Отклонена");
  }

  function renderOverview(data) {
    var s = data.stats || {};
    $("statUsers").textContent = s.users || 0;
    $("statDevices").textContent = s.devices || 0;
    $("statNew").textContent = s.new_orders || 0;
    $("statLicenses").textContent = s.licenses || 0;

    var tbody = $("ordersBody");
    tbody.innerHTML = "";
    var orders = data.orders || [];
    if (!orders.length) {
      var tr = el("tr");
      var td = el("td", "muted", "Заявок нет");
      td.colSpan = 8;
      tr.appendChild(td);
      tbody.appendChild(tr);
    }
    orders.forEach(function (o) {
      var row = el("tr");
      row.appendChild(el("td", "", "#" + o.id));

      var userTd = el("td");
      userTd.appendChild(el("div", "", o.user_name || ""));
      userTd.appendChild(el("div", "muted small", o.email || ""));
      row.appendChild(userTd);

      var devTd = el("td");
      devTd.appendChild(el("span", "mono", o.serial || ""));
      devTd.appendChild(el("div", "muted small", o.model_title || ""));
      row.appendChild(devTd);

      row.appendChild(el("td", "", kindTitle(data.kinds, o.kind)));
      row.appendChild(el("td", "", (o.amount_rub || 0) + " ₽"));

      var statusTd = el("td");
      statusTd.appendChild(statusBadge(o.status));
      row.appendChild(statusTd);

      var codeTd = el("td");
      if (o.code) codeTd.appendChild(el("span", "mono code", o.code));
      else codeTd.textContent = "—";
      row.appendChild(codeTd);

      var actTd = el("td", "actions");
      if (o.status === "new") {
        var okBtn = el("button", "btn btn-small", "✅ Подтвердить");
        okBtn.type = "button";
        okBtn.addEventListener("click", function () { approveOrder(o.id, okBtn); });
        actTd.appendChild(okBtn);
        var noBtn = el("button", "btn btn-small btn-ghost", "❌ Отклонить");
        noBtn.type = "button";
        noBtn.addEventListener("click", function () { rejectOrder(o.id, noBtn); });
        actTd.appendChild(noBtn);
      }
      if (o.note) actTd.appendChild(el("div", "muted small", o.note));
      row.appendChild(actTd);

      tbody.appendChild(row);
    });

    var modelsBody = $("modelsBody");
    modelsBody.innerHTML = "";
    (data.models || []).forEach(function (m) {
      var tr = el("tr");
      tr.appendChild(el("td", "mono", m.slug));
      tr.appendChild(el("td", "", m.title));
      tr.appendChild(el("td", "", (m.price_rub || 0) + " ₽"));
      modelsBody.appendChild(tr);
    });

    var eventsBody = $("eventsBody");
    eventsBody.innerHTML = "";
    (data.events || []).forEach(function (ev) {
      var tr = el("tr");
      tr.appendChild(el("td", "muted small", (ev.created_at || "").replace("T", " ").slice(0, 19)));
      tr.appendChild(el("td", "mono", ev.action));
      tr.appendChild(el("td", "", ev.detail || ""));
      eventsBody.appendChild(tr);
    });
  }

  function refresh() {
    return api("/api/v1/admin/overview")
      .then(function (data) {
        renderOverview(data);
        setFlash("panelStatus", "", false);
      })
      .catch(function (err) {
        setFlash("panelStatus", "⚠️ Ошибка: " + err.message, true);
      });
  }

  function approveOrder(id, btn) {
    btn.disabled = true;
    api("/api/v1/admin/orders/" + id + "/approve", { method: "POST" })
      .then(function (r) {
        setFlash("panelStatus", "✅ Код выдан: " + r.code, false);
        return refresh();
      })
      .catch(function (err) {
        setFlash("panelStatus", "⚠️ Ошибка: " + err.message, true);
        btn.disabled = false;
      });
  }

  function rejectOrder(id, btn) {
    var comment = prompt("Причина отказа:", "");
    if (comment === null) return;
    btn.disabled = true;
    api("/api/v1/admin/orders/" + id + "/reject", {
      method: "POST",
      body: JSON.stringify({ comment: comment })
    })
      .then(function () {
        setFlash("panelStatus", "Заявка отклонена", false);
        return refresh();
      })
      .catch(function (err) {
        setFlash("panelStatus", "⚠️ Ошибка: " + err.message, true);
        btn.disabled = false;
      });
  }

  document.addEventListener("DOMContentLoaded", function () {
    $("apiBase").value = localStorage.getItem(API_KEY) || defaultApi();

    $("loginForm").addEventListener("submit", function (e) {
      e.preventDefault();
      setFlash("loginStatus", "⏳ Проверка…", false);
      localStorage.setItem(API_KEY, getApi());
      api("/api/v1/admin/login", {
        method: "POST",
        body: JSON.stringify({ email: $("email").value.trim(), password: $("password").value })
      })
        .then(function (r) {
          localStorage.setItem(TOKEN_KEY, r.token);
          $("adminWho").textContent = (r.user && r.user.email) || "";
          setFlash("loginStatus", "", false);
          showPanel();
          return refresh();
        })
        .catch(function (err) {
          setFlash("loginStatus", "❌ " + err.message, true);
        });
    });

    $("logoutBtn").addEventListener("click", function () { logout(false); });
    $("refreshBtn").addEventListener("click", function () { refresh(); });

    $("modelForm").addEventListener("submit", function (e) {
      e.preventDefault();
      api("/api/v1/admin/models", {
        method: "POST",
        body: JSON.stringify({
          slug: $("mSlug").value.trim(),
          title: $("mTitle").value.trim(),
          description: $("mDesc").value.trim(),
          price_rub: parseInt($("mPrice").value, 10) || 7000
        })
      })
        .then(function () {
          $("mSlug").value = "";
          $("mTitle").value = "";
          $("mDesc").value = "";
          setFlash("panelStatus", "Модель добавлена", false);
          return refresh();
        })
        .catch(function (err) {
          setFlash("panelStatus", "⚠️ Ошибка: " + err.message, true);
        });
    });

    if (getToken()) {
      showPanel();
      refresh();
    } else {
      showLogin();
    }
  });
})();
