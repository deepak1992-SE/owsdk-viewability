# OpenWrap SDK — On-Device OM Viewability: Implementation Plan

**Approach:** OM SDK only — real IAB-certified geometry events  
**Replaced:** `getGlobalVisibleRect()` native approach (removed)  
**Status:** Implemented and working in demo app

---

## Problem Statement

DSPs want to buy **viewable** inventory but OpenWrap SDK bid requests carry no viewability signal.
Buyers must trust blind averages or third-party tags. Result: conservative bidding, lower CPMs.

**Root cause identified from comparing IMA SDK vs PMOW SDK:**

| | IMA SDK (Google video) | PMOW SDK (before this hackathon) |
|---|---|---|
| Rendering | Native player (`ExoPlayer`) | WebView |
| OM session owner | IMA SDK (first-party) | GAM's inner WebView |
| `imp.metric` in bid request | Yes — Google sends it automatically | **No — missing entirely** |
| Buyer viewability history | Available | **Blind — no data sent to DSP** |
| Result | Higher CPMs | Lower CPMs (conservative bids) |

The "always lower viewability" on PMOW SDK is two compounding problems:
1. **No measurement signal sent** — buyers had no `imp.metric` to read, so they bid blind
2. **WebView indirection** — OM SDK → JS script → `@JavascriptInterface` bridge → native; any break = missed measurement. IMA SDK has zero indirection (native player).

---

## Why OM SDK (Not `getGlobalVisibleRect()`)

| | `getGlobalVisibleRect()` (removed) | OM SDK (current) |
|--|---|---|
| Data source | Android view system | IAB-certified OM SDK |
| Trusted by DSPs | No | Yes — DSPs look for `vendor:"omid"` |
| Handles iframes | No | Yes |
| Handles obstructions | No | Yes (friendly/unfriendly obstruction tracking) |
| Industry standard | No | Yes — same as IMA SDK, AppLovin MAX |

---

## Competitor Comparison: How Others Handle `imp.metric`

| SDK | How imp.metric gets populated |
|-----|-------------------------------|
| **IMA SDK (Google)** | OM SDK session managed internally → fires to Google's ad server automatically |
| **AppLovin MAX** | OM SDK geometry events → internal MRC state machine → `imp.metric` auto-populated in bid request |
| **Smaato** | Third-party vendors (IAS, Moat) inject scripts → vendor reports rate to exchange |
| **Verve** | IAB OM SDK certified — measurement partners provide viewability signal |
| **OpenWrap SDK (before)** | Nothing — `imp.metric` absent from bid request |

**The design gap:** Every competitor populates `imp.metric` internally. OpenWrap SDK's `POBImpression` has no `setMetric()` API — and it shouldn't be a public setter. The population should happen inside the SDK automatically, the same way AppLovin MAX does it.

---

## What We Built (Hackathon Proof-of-Concept)

### Full Pipeline

```
Ad WebView loads
      │
      ▼
owsdk-omid-verification-script.js  (injected into WebView)
  Subscribes to OM SDK ad session
  Receives: impression, geometryChange events
  Calls: window.OWSdkAndroidBridge.onOmidEvent(json)
      │
      ▼
OmidEventBridge.java  (@JavascriptInterface)
  Parses OM event JSON
  MRC logic: ≥50% pixels in view for ≥1 continuous second
  On MRC pass → ViewabilityStore.record(adUnitId, true, "omid")
      │
      ▼
ViewabilityStore.java
  Reads/upserts Room DB record per ad unit
  Logs: VIEWABLE ✓ | source=omid | rate=X.XXXX (V/T)
      │
      ▼
Room DB  (ow_viewability.db)
  viewability_records: adUnitId, totalImpressions, viewableImpressions, lastUpdatedMs
      │
      ▼
Next loadAd() call
  attachViewabilityMetric() reads DB rate
  Logs ideal imp.metric[] format (2 entries)
  Attaches via POBImpression.setCustomParam("dctr")  ← SDK v4.12.0 bridge
      │
      ▼
Outgoing bid request
  imp.ext.bidder.pubmatic.keywords → dctr=omid_supported=1|viewability_rate=X.XXXX
```

---

## Files Added / Modified

| File | Role |
|------|------|
| `assets/owsdk-omid-verification-script.js` | OM SDK verification script — subscribes to ad session, posts events to Android bridge |
| `OmidEventBridge.java` | `@JavascriptInterface` — receives OM geometry events, enforces MRC 1s timer, writes to ViewabilityStore |
| `ViewabilityStore.java` | Single DB write path — both real OM events (`source=omid`) and simulation |
| `db/ViewabilityRecord.java` | Room `@Entity` — `totalImpressions`, `viewableImpressions`, `lastUpdatedMs` |
| `db/ViewabilityDao.java` | Room DAO — `getByAdUnit()`, `getAll()`, `upsert()` |
| `db/ViewabilityDatabase.java` | Room DB singleton (`ow_viewability.db`) |
| `DFPBannerActivity.java` | Orchestrates everything — bridge injection, bid signal attachment, simulation |
| `OpenWrapSampleApp.java` | Enables `WebView.setWebContentsDebuggingEnabled(true)` for Chrome DevTools |

---

## Key Implementation Details

### OmidEventBridge — MRC Logic
```java
// MRC Display Ad Standard: ≥50% pixels in view for ≥1 continuous second
private static final float MRC_PIXEL_RATIO = 0.50f;
private static final long  MRC_DURATION_MS = 1000L;

// geometryChange: starts 1s postDelayed when ≥50%, resets when drops below
// evaluateMrcTimer: fires after 1s → store.record(adUnitId, true, "omid")
```

### Two-WebView Injection
Each MREC slot has 2 WebViews: OpenWrap shell + GAM inner.
`collectWebViews()` traverses the full view hierarchy and injects the same shared bridge into all of them. The OM SDK session is active in whichever WebView has the ad creative — the bridge is ready in both.

### Simulation Auto-Triggers `source=omid`
Simulation no longer calls `store.record()` directly. For viewable slots it posts synthetic OM geometry events to the real `OmidEventBridge`, which then runs the actual 1s MRC timer:
```java
bridge.onOmidEvent(impressionJson);   // resets MRC state
bridge.onOmidEvent(geometryJson);     // percentageInView:100 → starts 1s timer
// 1000ms later: evaluateMrcTimer() → store.record(adUnitId, true, "omid")
```
Dwell is set to 1400ms at viewable slots to ensure the MRC timer fires before advancing.

### imp.metric Signal Format (OpenRTB 2.x, page 12)
```json
"metric": [
  { "type": "viewability", "value": 1.0, "vendor": "omid" },
  {
    "type": "viewability",
    "value": 0.7600,
    "vendor": "pubmatic-omid-derived",
    "ext": { "lookback_hours": 168, "model_version": "v1.0", "data_source": "omid-impression-events" }
  }
]
```
Currently attached via `dctr` keyword (SDK v4.12.0 has no `setMetric()` API).

---

## Production Engineering Ask (Post-Hackathon)

The hackathon proves the measurement pipeline works. The remaining gap is that this logic lives in app code — it must move into the OpenWrap SDK core so all partners get it automatically.

### What the SDK team needs to build

1. **`POBImpression.setMetric(List<POBMetric>)`** — new internal API (not necessarily public)
2. **Internal OM session listener inside `POBBannerView`** — replicates `OmidEventBridge` logic inside SDK, zero app-developer involvement
3. **SDK-managed persistence** — equivalent to `ViewabilityStore` + Room DB, survives app restarts

### Why it must be in the SDK (not app code)

Partners like **AppLovin MAX, IronSource, Google mediation** include the OpenWrap SDK `.aar`. They have no access to the app's `Activity`, no `ViewabilityDatabase`, no way to inject bridges. If the logic lives in app code, they can never use it.

**Target state:** Include the `.aar` → `imp.metric` appears in every bid request automatically. Zero integration burden on partners. Same model as IMA SDK and AppLovin MAX.

---

## MRC Standard Reference

| Criterion | Threshold | Who checks it |
|-----------|-----------|---------------|
| Pixel in-view | ≥50% of ad pixels visible | OM SDK `percentageInView` → `OmidEventBridge` |
| Duration | ≥1 continuous second at ≥50% | `postDelayed(1000ms)` in `OmidEventBridge` |
| Standard | IAB MRC Display Ad | Applied identically to IMA SDK / AppLovin MAX |
