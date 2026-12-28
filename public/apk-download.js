(function () {
  function formatMb(bytes) {
    var num = Number(bytes || 0);
    if (!Number.isFinite(num) || num <= 0) return "";
    return (num / (1024 * 1024)).toFixed(1) + " MB";
  }

  function showNotice(message, isError) {
    var notice = document.getElementById("apkStatusNotice");
    if (notice) {
      notice.textContent = message;
      notice.style.color = isError ? "#b91c1c" : "";
    }
    var banner = document.getElementById("portalBanner");
    if (banner && isError) {
      banner.textContent = message;
      banner.className = "banner banner-error";
      banner.classList.remove("hidden");
    }
  }

  function uniqueUrls(items) {
    var seen = {};
    var out = [];
    for (var i = 0; i < items.length; i++) {
      var u = String(items[i] || "").trim();
      if (!u || seen[u]) continue;
      seen[u] = true;
      out.push(u);
    }
    return out;
  }

  async function probeApkUrl(url) {
    try {
      var resp = await fetch(url, { method: "HEAD", cache: "no-store" });
      if (!resp.ok) return null;
      var ct = String(resp.headers.get("content-type") || "").toLowerCase();
      // Never treat an HTML 404/SPA fallback page as a valid APK file.
      if (ct.indexOf("text/html") !== -1) return null;
      var len = Number(resp.headers.get("content-length") || 0);
      return { url: resp.url || url, sizeBytes: len };
    } catch (e) {
      return null;
    }
  }

  async function resolveApk() {
    var meta = null;
    try {
      var metaResp = await fetch("./apk/version.json", { cache: "no-store" });
      if (metaResp.ok) {
        var metaCt = String(metaResp.headers.get("content-type") || "").toLowerCase();
        if (metaCt.indexOf("text/html") === -1) {
          meta = await metaResp.json();
        }
      }
    } catch (e) {
      meta = null;
    }

    var candidates = uniqueUrls([
      meta && meta.externalApkUrl ? meta.externalApkUrl : "",
      "./apk/highway-eye.apk",
      "/apk/highway-eye.apk",
      meta && meta.apkUrl ? meta.apkUrl : ""
    ]);

    for (var i = 0; i < candidates.length; i++) {
      var u = candidates[i];
      if (/^https?:\/\//i.test(u) && u.indexOf(window.location.origin) !== 0) {
        // Cross-origin external APK link (e.g., GitHub Releases / CDN) — avoid CORS HEAD failure
        return { url: u, sizeBytes: Number(meta?.apkSizeBytes || 0), meta: meta, verified: false };
      }
      var found = await probeApkUrl(u);
      if (found) {
        return {
          url: found.url,
          sizeBytes: found.sizeBytes || Number(meta?.apkSizeBytes || 0),
          meta: meta,
          verified: true
        };
      }
    }
    return { url: "", sizeBytes: 0, meta: meta, verified: false };
  }

  function triggerDirectDownload(url) {
    var a = document.createElement("a");
    a.href = url;
    a.setAttribute("download", "highway-eye.apk");
    a.setAttribute("type", "application/vnd.android.package-archive");
    a.style.display = "none";
    document.body.appendChild(a);
    a.click();
    setTimeout(function () {
      if (a.parentNode) a.parentNode.removeChild(a);
    }, 1000);
  }

  var resolvedPromise = resolveApk();

  resolvedPromise.then(function (info) {
    if (info.url) {
      var mb = formatMb(info.sizeBytes);
      var ver = info.meta?.versionName || "1.0";
      showNotice(
        "APK Ready for Download (v" + ver + (mb ? " • " + mb : "") + ") • Android 7.0+",
        false
      );
      var links = document.querySelectorAll("[data-apk-download]");
      for (var i = 0; i < links.length; i++) {
        links[i].setAttribute("href", info.url);
      }
    } else {
      showNotice(
        "APK file is not yet published on this server. Deploy public/apk/highway-eye.apk to enable direct download.",
        false
      );
    }
  });

  document.addEventListener("click", function (ev) {
    var link = ev.target && ev.target.closest ? ev.target.closest("[data-apk-download]") : null;
    if (!link) return;
    ev.preventDefault();
    resolvedPromise.then(function (info) {
      if (info.url) {
        triggerDirectDownload(info.url);
      } else {
        showNotice(
          "Download unavailable on this host yet — please deploy the latest public/apk/highway-eye.apk file to Firebase Hosting / GitHub Pages.",
          true
        );
      }
    });
  });
})();
