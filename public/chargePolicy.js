// Shared Service Charge & Conditions Policy for Highway Eye Network Web Portals
// Mirrors app/src/main/java/com/example/data/ServiceChargePolicy.kt

export const MEDAK_HUB_LAT = 18.0453;
export const MEDAK_HUB_LNG = 78.2608;
export const CHEGUNTA_HUB_LAT = 17.9713;
export const CHEGUNTA_HUB_LNG = 78.4618;
export const SERVICE_RANGE_RADIUS_KM = 10.0;
export const MEDAK_FREE_RADIUS_KM = SERVICE_RANGE_RADIUS_KM;
export const CHEGUNTA_FREE_RADIUS_KM = SERVICE_RANGE_RADIUS_KM;
export const MIN_VISITING_CHARGE_INR = 300;
export const NEW_INSTALL_FREE_SERVICES_LIMIT = 5;

const EARTH_RADIUS_KM = 6371.0;

export function isNewCctvInstallationCategory(category) {
  const clean = String(category || "").trim().toLowerCase();
  const isNewInstall =
    clean.includes("new cctv installation") ||
    clean.includes("cctv installation") ||
    clean.includes("new installation");
  return isNewInstall && (clean.includes("cctv") || clean.includes("camera"));
}

export function isCctvCategory(category) {
  if (isNewCctvInstallationCategory(category)) return false;
  const clean = String(category || "").trim().toLowerCase();
  return clean.includes("cctv") ||
    clean.includes("camera") ||
    clean.includes("dvr") ||
    clean.includes("nvr");
}

export function isSiteVisitOrMaintenanceCategory(category) {
  if (isNewCctvInstallationCategory(category)) return false;
  const clean = String(category || "").trim().toLowerCase();
  return clean.includes("site visit") ||
    clean.includes("maintenance") ||
    clean.includes("inspection") ||
    clean.includes("survey") ||
    clean.includes("servicing") ||
    clean.includes("service visit");
}

export function isChargeableVisitCategory(category) {
  return isCctvCategory(category) || isSiteVisitOrMaintenanceCategory(category);
}

export function isInternetCategory(category) {
  if (isChargeableVisitCategory(category)) return false;
  const clean = String(category || "").trim().toLowerCase();
  return clean.includes("internet") ||
    clean.includes("fiber") ||
    clean.includes("wifi") ||
    clean.includes("wi-fi") ||
    clean.includes("router") ||
    clean.includes("broadband") ||
    clean.includes("network");
}

export function calculateHaversineKm(lat1, lng1, lat2, lng2) {
  const toRad = (deg) => (deg * Math.PI) / 180;
  const dLat = toRad(lat2 - lat1);
  const dLng = toRad(lng2 - lng1);
  const a =
    Math.sin(dLat / 2) ** 2 +
    Math.cos(toRad(lat1)) * Math.cos(toRad(lat2)) * Math.sin(dLng / 2) ** 2;
  const c = 2 * Math.asin(Math.sqrt(Math.min(1, Math.max(0, a))));
  return Math.round(EARTH_RADIUS_KM * c * 10) / 10;
}

export function computeChargeEstimate(category, latitude = 0, longitude = 0, freeServiceApplied = false) {
  const cleanCat = String(category || "").trim();
  const isNewCctvInstall = isNewCctvInstallationCategory(cleanCat);
  const isCctv = !isNewCctvInstall && isCctvCategory(cleanCat);
  const isSiteVisitOrMaint = !isNewCctvInstall && !isCctv && isSiteVisitOrMaintenanceCategory(cleanCat);
  const isChargeable = isCctv || isSiteVisitOrMaint;
  const isInternet = !isNewCctvInstall && isInternetCategory(cleanCat);
  const applyFreeService = !isNewCctvInstall && Boolean(freeServiceApplied);

  const lat = Number(latitude || 0);
  const lng = Number(longitude || 0);
  const hasGps = lat !== 0 || lng !== 0;
  const distanceMedakKm = hasGps ? calculateHaversineKm(MEDAK_HUB_LAT, MEDAK_HUB_LNG, lat, lng) : 0;
  const distanceCheguntaKm = hasGps ? calculateHaversineKm(CHEGUNTA_HUB_LAT, CHEGUNTA_HUB_LNG, lat, lng) : 0;
  const useMedak = distanceMedakKm <= distanceCheguntaKm;
  const nearestHubName = useMedak ? "Medak" : "Chegunta";
  const nearestDistanceKm = useMedak ? distanceMedakKm : distanceCheguntaKm;
  const beyondRadius = !isNewCctvInstall && hasGps && nearestDistanceKm > SERVICE_RANGE_RADIUS_KM;
  const extraKm = beyondRadius ? Math.round((nearestDistanceKm - SERVICE_RANGE_RADIUS_KM) * 10) / 10 : 0;
  const fuelApplicable = !isNewCctvInstall && (applyFreeService || beyondRadius);
  const baseCharge = isNewCctvInstall || applyFreeService ? 0 : isChargeable ? MIN_VISITING_CHARGE_INR : 0;

  let chargeLabel = "";
  if (isNewCctvInstall) {
    chargeLabel = "₹0 Visit Charge (New CCTV Installation — No Charges)";
  } else if (applyFreeService) {
    chargeLabel = `₹0 Free Service (1-Yr New Install: ${NEW_INSTALL_FREE_SERVICES_LIMIT} Free) + Fuel Charges`;
  } else if (isCctv && beyondRadius) {
    chargeLabel = `₹${MIN_VISITING_CHARGE_INR} Min. Visit (CCTV) + Petrol`;
  } else if (isCctv) {
    chargeLabel = `₹${MIN_VISITING_CHARGE_INR} Min. Visit Charge (CCTV)`;
  } else if (isSiteVisitOrMaint && beyondRadius) {
    chargeLabel = `₹${MIN_VISITING_CHARGE_INR} Min. Visit (Site Visit & Maintenance) + Petrol`;
  } else if (isSiteVisitOrMaint) {
    chargeLabel = `₹${MIN_VISITING_CHARGE_INR} Min. Visit Charge (Site Visit & Maintenance)`;
  } else if (isInternet && beyondRadius) {
    chargeLabel = "₹0 Visit (Internet) + Petrol Charges";
  } else if (isInternet) {
    chargeLabel = "₹0 Visit Charge (Internet — Free)";
  } else if (beyondRadius) {
    chargeLabel = "₹0 Visit Charge + Petrol Charges";
  } else {
    chargeLabel = "₹0 Visit Charge (Site Visit / Maintenance / CCTV: ₹300)";
  }

  let bigHeadline = "₹0 VISIT CHARGE";
  if (applyFreeService) {
    bigHeadline = "₹0 FREE SERVICE (1-YR PLAN)";
  } else if (isChargeable) {
    bigHeadline = `₹${MIN_VISITING_CHARGE_INR} MIN. VISIT CHARGE`;
  }

  let bigSubHeadline = "INTERNET SERVICE • FREE VISIT";
  if (isNewCctvInstall) {
    bigSubHeadline = "NEW CCTV INSTALLATION • NO CHARGES";
  } else if (applyFreeService) {
    bigSubHeadline = "1-YR NEW INSTALL (5 FREE SERVICES) • FUEL CHARGES APPLY";
  } else if (beyondRadius) {
    bigSubHeadline = "+ PETROL / FUEL CHARGES APPLICABLE";
  } else if (isCctv) {
    bigSubHeadline = "CAMERAS / CCTV SERVICE • 10 KM MEDAK & CHEGUNTA";
  } else if (isSiteVisitOrMaint) {
    bigSubHeadline = "SITE VISIT & MAINTENANCE • 10 KM MEDAK & CHEGUNTA";
  }

  let serviceAreaLabel = "";
  if (isNewCctvInstall && hasGps) {
    serviceAreaLabel = `${nearestDistanceKm.toFixed(1)} km from ${nearestHubName} • No visiting or petrol charge for New CCTV Installation`;
  } else if (isNewCctvInstall) {
    serviceAreaLabel = "New CCTV Installation • No visiting or petrol charge applicable";
  } else if (!hasGps && applyFreeService) {
    serviceAreaLabel = "Fuel charges applicable • 10 km from Medak & 10 km from Chegunta (capture GPS for distance)";
  } else if (!hasGps) {
    serviceAreaLabel = "10 km from Medak & 10 km from Chegunta • Capture GPS to verify petrol charge";
  } else if (beyondRadius) {
    serviceAreaLabel = `${nearestDistanceKm.toFixed(1)} km from ${nearestHubName} (${extraKm.toFixed(1)} km beyond 10 km) — Fuel/petrol charges applicable`;
  } else if (applyFreeService) {
    serviceAreaLabel = `${nearestDistanceKm.toFixed(1)} km from ${nearestHubName} • Fuel charges applicable (New Install free service)`;
  } else {
    serviceAreaLabel = `${nearestDistanceKm.toFixed(1)} km from ${nearestHubName} (Within 10 km — No extra petrol charge)`;
  }

  const conditionsTitle = isNewCctvInstall
    ? "New CCTV Installation"
    : isCctv
      ? "Cameras / CCTV Charges & Conditions"
      : isSiteVisitOrMaint
        ? "Site Visit & Maintenance Charges & Conditions"
        : "Service Charges & Conditions";

  const conditions = [];
  if (!isNewCctvInstall) {
    if (applyFreeService) {
      conditions.push(
        `New Installation 1-year plan applied (up to ${NEW_INSTALL_FREE_SERVICES_LIMIT} free services) — ₹0 visit fee, fuel charges applicable.`
      );
    }
    if (isChargeable) {
      conditions.push(
        `Minimum ₹${MIN_VISITING_CHARGE_INR} visiting charge applies for Site Visit, Maintenance & Cameras/CCTV services.`
      );
    }
    conditions.push("Internet complaints & broadband issues: ₹0 visiting charge.");
    conditions.push(
      `New Installation customers: ${NEW_INSTALL_FREE_SERVICES_LIMIT} free services in 1 year (fuel charges applicable).`
    );
    conditions.push(
      `Service range: ${SERVICE_RANGE_RADIUS_KM} km from Medak and ${SERVICE_RANGE_RADIUS_KM} km from Chegunta. Beyond ${SERVICE_RANGE_RADIUS_KM} km, petrol/fuel charges apply.`
    );
    if (isChargeable) {
      conditions.push("Spare parts, hardware, cabling & extra repair work are billed separately after inspection.");
    }
  }

  return {
    category: cleanCat,
    isCctv,
    isNewCctvInstall,
    isSiteVisitOrMaint,
    isChargeable,
    isInternet,
    hasGps,
    distanceKm: nearestDistanceKm,
    distanceMedakKm,
    distanceCheguntaKm,
    nearestHubName,
    beyondRadius,
    extraKm,
    fuelApplicable,
    baseCharge,
    freeServiceApplied: applyFreeService,
    chargeLabel,
    bigHeadline,
    bigSubHeadline,
    serviceAreaLabel,
    conditionsTitle,
    conditions
  };
}

function makeNode(tag, className, text) {
  const node = document.createElement(tag);
  if (className) node.className = className;
  if (text !== undefined && text !== null) node.textContent = String(text);
  return node;
}

export function renderChargeBanner(container, estimate, opts = {}) {
  if (!container) return;
  const { checkboxId = "", onWarrantyToggle = null } = opts;

  container.classList.remove("charge-free", "charge-fuel");
  if (estimate.fuelApplicable && !estimate.freeServiceApplied) {
    container.classList.add("charge-fuel");
  } else if (estimate.freeServiceApplied || !estimate.isChargeable) {
    container.classList.add("charge-free");
  }

  container.replaceChildren();
  container.append(
    makeNode(
      "div",
      "charge-policy-eyebrow",
      estimate.isChargeable ? "APPLICABLE CHARGES & CONDITIONS" : "APPLICABLE SERVICE CHARGES"
    ),
    makeNode("div", "charge-policy-headline", estimate.bigHeadline),
    makeNode("div", "charge-policy-subheadline", estimate.bigSubHeadline),
    makeNode("div", "charge-policy-detail", estimate.chargeLabel),
    makeNode("div", "charge-policy-distance", estimate.serviceAreaLabel)
  );

  if (!estimate.isNewCctvInstall && checkboxId && typeof onWarrantyToggle === "function") {
    const label = makeNode("label", "charge-warranty-row");
    const checkbox = document.createElement("input");
    checkbox.type = "checkbox";
    checkbox.id = checkboxId;
    checkbox.checked = estimate.freeServiceApplied;
    checkbox.addEventListener("change", () => onWarrantyToggle(checkbox.checked));
    label.append(
      checkbox,
      makeNode(
        "span",
        "",
        `New Installation customer (within 1 year / ${NEW_INSTALL_FREE_SERVICES_LIMIT} free services — fuel charges applicable)`
      )
    );
    container.append(label);
  }

  if (estimate.isChargeable && estimate.conditions.length > 0) {
    const condWrap = makeNode("div", "charge-policy-conditions");
    condWrap.append(makeNode("div", "charge-policy-conditions-title", estimate.conditionsTitle));
    const ul = document.createElement("ul");
    for (const rule of estimate.conditions) {
      ul.append(makeNode("li", "", rule));
    }
    condWrap.append(ul);
    container.append(condWrap);
  } else if (estimate.isNewCctvInstall) {
    container.append(
      makeNode(
        "div",
        "muted",
        "No visiting or petrol charges apply for New CCTV Installation tickets."
      )
    );
  } else {
    container.append(
      makeNode(
        "div",
        "muted",
        "Site Visit / Maintenance / Cameras: ₹300 Min. • Internet: ₹0 • New Install: 5 Free Services / 1 Year (Fuel Applicable) • Service range: 10 km from Medak & 10 km from Chegunta (Petrol beyond 10 km)."
      )
    );
  }
}

export function createChargeTicketBadge(estimate) {
  const cls = estimate.fuelApplicable && !estimate.freeServiceApplied
    ? "charge-ticket-badge charge-fuel"
    : estimate.freeServiceApplied || !estimate.isChargeable
      ? "charge-ticket-badge charge-free"
      : "charge-ticket-badge";
  return makeNode("div", cls, estimate.chargeLabel);
}
