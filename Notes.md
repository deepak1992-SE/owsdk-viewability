Notes :
Slide 1 - 
Welcome everyone. Today we're closing a measurable revenue gap between OpenWrap SDK and Google Open Bidding. Our hackathon project adds IAB OM SDK viewability measurement to every OW SDK bid request — the same signal IMA SDK and AppLovin MAX send automatically. We'll also web and MWeb equivalent using Prebid's bidViewable module. Two connected projects, one root cause, live demos for both. 


Slide 2 - 

I'm Deepak Kumar Solution Engineer from Mid Market Team. This project started from a simple question: why is OW SDK eCPM consistently below Google OB on the same inventory? The answer — zero viewability signal in bid requests — led directly to this hackathon project. Everything you'll see today was built, measured, and is running live.

Slide  - 3
We have two connected projects today. The first — through the Live Demo slide — covers the Android OM SDK integration: how we measure viewability on-device, store it in Room DB, and inject it into bid requests. The second— solves the same problem for web and mobile web using Prebid's bidViewable module which is also MRC-compliant, for both I have working demos.


Slide 4 - 
The core message: zero viewability signal means DSPs bid blind. IMA SDK fixed this years ago by wiring OM SDK into its render path — it auto-populates imp.metric on every impression. AppLovin MAX does the same. Every major SDK does this except OW SDK. The 0% figure is not a threshold or sample — it is every single OW SDK bid request today. Revenue at Risk will be quantified on the next slides: $568K to $2.27M annually depending on improvement level. Pause on that before moving forward.


Slide 5 - 
Problems that we have today. We have no on-device measurement at all. Blind Bid Requests is the direct consequence — DSPs price our inventory conservatively because they have no viewability history. Missing SDK API and no cross-session persistence is the technical blocker preventing a quick fix. Together they explain the 85.9% eCPM gap versus Google OB. IMA SDK resolved all three in one architectural decision: wire OM SDK into the rendering path and everything flows automatically. That is exactly the approach we replicate.


Slide 6 - 
The solution has three components that chain together. MRC Measurement: we inject our verification script into the ad WebView at render time. OM SDK fires geometryChange events in JavaScript, OmidEventBridge.java applies the MRC check — 50% pixels visible for 1 continuous second — the exact same standard IMA SDK uses. Room DB Persistence: one row per ad unit, updated every impression, survives app restarts and session boundaries. For hackthaon I am showing Bid Enrichment under the dctr keyword carries the measured rate into every outgoing bid request,Imp.metric is not possible because there is no such binalry present in OpenWrap SDK as of now. 


Slide 7 - 
Walk left to right through the pipeline. Ad renders in WebView — our verification script is already injected at render time, no extra network call. OM SDK fires geometryChange events in JavaScript — OmidEventBridge routes these to native Java. OmidEventBridge checks two MRC thresholds: 50% pixels in view, 1 continuous second — both must pass. Pass means write to Room DB, ow_viewability.db. On the next loadAd(), attachViewabilityMetric reads the stored rate and sets it in the dctr keyword. Entire pipeline is on-device — no added latency, no server dependency. DSPs receive a proven, MRC-compliant viewability signal on every subsequent impression.


Slide 8 - 
The left column is qualitative — publishers gain signal, DSPs gain confidence, zero server-side integration burden for publishers. The right column is the business case. The 85.9% efficiency gain is the current eCPM gap between Google OB and OW SDK on display inventory — not a projection, a measured gap. $1.14M is the Base Case: 50% eCPM improvement, a conservative assumption. $2.27M is full OB parity — the ceiling if we achieve complete signal equivalence. These numbers come directly from the next slide — the math is there if you want to verify it. For PMs: this is the justification for prioritising POBImpression.setMetric in the next SDK release cycle.

Slide 9 - 
Transparent about the math so anyone can check it. Google OB display eCPM is $0.747, OW SDK today is $0.402 — a $0.345 gap, 85.9%. Multiplied across 6.59 billion OW SDK display impressions in a month. Even at 25% improvement — the most conservative scenario — payback on engineering time is significant. The Base Case at $1.14M assumes 50% improvement, highlighted because it is achievable with viewability signal alone, without any other optimisation. Full OB parity at $2.27M is the ceiling. No market size assumptions, no projections — just the measured gap times the known impression volume.


Slide 10 - 
Three clear engineering asks from this hackathon. Phase 1: add POBImpression.setMetric() API so imp.metric goes into bid requests as a proper OpenRTB 2.6 field. The hackathon used the dctr keyword as a bridge to prove the full pipeline end-to-end without requiring SDK changes — Phase 1 formalises that into the standard. Phase 2 is the scale unlock: move the OM SDK session listener inside POBBannerView core. Right now our integration sits at the app layer, which means every mediation partner — AppLovin MAX, ironSource, any adapter where OW SDK runs under mediation — has to wire viewability separately, or gets nothing. Once OM SDK is in POBBannerView, every mediation integration inherits viewability automatically with zero extra work, exactly how IMA SDK works today. This is how we go from one publisher fixing it to every publisher getting it. Phase 3 is the analytics layer: 7-day rolling window, timestamped per-impression rows, per-publisher viewability dashboard.

Slide 11 -
Switch to the Android device now running com.pubmatic.openwrap.app. Five steps. Step 1 — cold start: DB is empty, no pre-seeded data, exactly like production. Step 2 — tap Simulate: watch for source=omid in Logcat — not source=simulation — the real IAB OM SDK 1-second timer fired natively on device. Step 3 — open DB Inspector: verify the viewability_records row in ow_viewability.db — total and viewable impression counts are both written. Step 4 — show the live bid request JSON: dctr keyword carries omid_supported=1 and the measured viewability rate. Step 5 for the engineering judge — Chrome DevTools at chrome://inspect: verification script running inside the ad WebView, geometryChange events firing with real percentageInView values. Keep this under 3 minutes.

Slide 12 -
Switching to the second project — same root problem, web context. Every Prebid bid request leaves our server with zero viewability signal. DSPs cannot distinguish a 53%-viewable above-fold slot from an 11%-viewable below-fold slot — so they price to the worst case. Bid Brains closes that loop using Prebid's bidViewable module, bidViewabilityIO.js, which uses the browser's native Intersection Observer API: 50% pixels visible for 1 continuous second — MRC compliant, same threshold as OM SDK. Measured rates are persisted per slot in SQLite and injected into the next auction via ortb2Imp.metric[]. Key finding on April 10: slot 1 showed Prebid at 39% versus GAM Active View at 27% — a 12 percentage point discrepancy. Neither measurement is wrong: GAM samples periodically, Prebid measures a viewability outcome. The discrepancy itself is valuable — it reveals exactly where the measurement gap lives.


Slide 13 -
Five demo steps. Step 1 — open viewability-tracker.html: five real ad slots with a live Prebid auction loading. Step 2 — scroll through all five slots and watch bidViewable events fire in console. Note the drop-off: div-1 at 53% above fold, div-5 at 11% below fold — scroll-depth physics, measured. Step 3 — Platform Comparison tab: Prebid, GAM Active View, and PubMatic UI side by side with colour-coded deltas. Step 4 — click Fetch GAM Data: live pull from GAM Reporting API v1, four-step async — create, run, poll, fetchRows — takes about 15 seconds, start it early. Step 5 — open viewability-tracker-ortb2.html, DevTools Network, filter trans, find metric[] in the imp[] payload — historical viewability fed back into the auction in real time. If the GAM fetch fails, fall back to the cached screenshot showing the same April 10 data.



Slide 14 -

Five questions to anticipate. What is different from IMA SDK? IMA uses ExoPlayer with no WebView — we inject a verification script into the ad WebView, same OM SDK events, different injection path. Why dctr instead of imp.metric? We need the POBImpression.setMetric() API — that is the Phase 1 ask. Shouldn't this be in the SDK core? Exactly right — Phase 2 ask, move it inside POBBannerView. Does dctr reach DSPs today? Yes — dctr is PubMatic's live dynamic targeting system, already in production. What about the Bid Brains GAM data lag? The 2 to 3 hour lag is real — we automate the pull so the comparison runs on yesterday's data, which is sufficient to set accurate viewability floors.

