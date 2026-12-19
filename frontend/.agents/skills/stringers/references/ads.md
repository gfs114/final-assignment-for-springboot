# Promo Videos — Dual-Track Social Viral + Evergreen Paid Ads (`stringers.io/en/ads/` · `stringers.io/ads/`)

Use this track when the user wants to **research how mobile apps grow via short-form video or photo carousels**, **write TikTok / Reels organic or creator scripts**, **plan faceless screen-recording or small-account launch content**, **benchmark evergreen Meta paid video ads**, or **turn an app's core demo into 3–5 swappable hooks**.

This library has **two complementary tracks — 100% free, zero login**, every single item paired with a deep, candid **frame-by-frame / slide-by-slide Markdown teardown** and raw media:

1. **Social Viral Track (`organic`, 1,125 items · 284 new earning apps)** — TikTok & Instagram Reels posts with **100K+ views** (**950 videos + 175 photo carousels**) from non-game apps launched within the last 12 months earning **≥ $20K/mo**. Covers official accounts, matrix accounts, founder accounts, ambassadors, disclosed ads, and creator/user posts — with candid flags on whether views look **boosted/paid (`boost: true`)** and whether the structure is truly reproducible (`verdict: "worth"` vs `"partial"`).
2. **Evergreen Paid Ads Track (`paid`, 814 items · 222 earning apps)** — Meta Ad Library video ads that kept running continuously for **60–865 days** (242 super-evergreen running ≥ 180 days) from non-game apps earning **≥ $10K/mo**.

> **Where did static Creative Play cards go?** Cross-case playbooks, category growth patterns, and fake-organic / paid-ROI synthesis now live in Stringers' **live Specialist Research Notebooks** (`tiktok-growth`, `paid-ads-creative`, plus 27 vertical researchers). Query them via `ask_anything` (see `references/market.md`) rather than static templates.

---

## Step 1 — Inspect the user's actual app & growth constraint first

Before pulling benchmarks, inspect the current workspace (or user brief) to lock down:
1. **The 2-second visual payoff**: what concrete before/after, output, score, relief, or delight is visible on screen immediately?
2. **Track fit**:
   - Zero ad budget / organic launch / matrix accounts / photo carousels → start with **Social Viral (`track="social"`)** (filter `worth_only=true`, `small_acct_only=true`, `faceless_only=true`, or `kind="photo"`).
   - Ready to spend on Meta paid UA / need ROI-proven creatives → start with **Evergreen Paid (`track="ads"`)** (filter `min_days=120`, `faceless_only=true`, `clean_ip_only=true`).
   - Full-funnel growth research → pull **both tracks** (`track="all"`) + check **`ask_anything`** for category-level researcher synthesis.
3. **Production constraint**: `faceless` (screen recording / carousel / B-roll / AI visuals), `light_pov` (hands / over-the-shoulder), or `talking` (on-camera founder/creator).

---

## Step 2 — Pull real teardowns (zero login, low token)

**Language:** use `https://stringers.io/ads/` (Chinese) when the user works in Chinese and `https://stringers.io/en/ads/` (English) otherwise.

**No workspace clutter:** never create `.dl/`, `tmp/`, or download folders inside the user's repo. Stream `.md` files straight from `curl -s` stdout; if caching the JSON index or inspecting a raw `.mp4`, write only to `/tmp/stringers-ads/`.

### Option A — Via Stringers MCP or zero-login Trial API (fastest, cleanest)

If Stringers MCP is connected (or via `POST https://stringers.io/mcp/trial/call` with zero login):
1. Call **`search_ad_plays`** with filters:
   - `track`: `"social"` | `"ads"` | `"all"`
   - `q`, `category`: keyword / category (matches both EN & ZH)
   - `kind`: `"video"` | `"photo"` (TikTok/Reels photo carousels)
   - `source`: `"official"` | `"matrix"` | `"founder"` | `"ambassador"` | `"paid_creator"` | `"undisclosed_creator_or_user"`
   - `faceless_only`: `true` · `small_acct_only`: `true` (<10K fans viral hits) · `worth_only`: `true` · `clean_ip_only`: `true` (ads)
   - `min_plays` / `min_days` / `min_rev` · `sort`: `"smart"` | `"plays"` | `"like_rate"` | `"days"` | `"rev"`
2. Fetch **2–4 full teardowns** using **`get_ad_teardown(ad_id="...")`** (`o_...` social video, `c_...` social carousel, `p_...` paid ad).
3. For broader category strategy, fake-organic forensics, or monetization tie-in, call **`ask_anything`** (note: specialist notebooks are written in Chinese — start with `action="list"` on `scope="tiktok-growth"` or `"paid-ads-creative"`, or grep with Chinese/bilingual terms like `"投流|自然量|矩阵|图文|录屏|hook"`).

### Option B — Direct static JSON + Markdown fetch (zero API calls, works anywhere)

Download the compact dual-track index to `/tmp/stringers-ads/` once and filter locally (never dump the whole JSON to stdout):

```bash
mkdir -p /tmp/stringers-ads && curl -s https://stringers.io/en/ads/ads_v2_index.json -o /tmp/stringers-ads/index_v2.json
```

Filter **Social Viral (`organic`)** — e.g., faceless top picks or photo carousels:
```bash
python3 -c "import json; O=json.load(open('/tmp/stringers-ads/index_v2.json'))['organic']; [print(x['rid'], x['kind'], x['plays'], f\"{x['lr']}%\", x['cat'], x['app'], x['label'], x['vr'], sep=' | ') for x in O if x['tier']=='faceless' and x['verdict']=='worth'][:15]"
```

Filter **Evergreen Paid (`paid`)** — e.g., faceless, clean IP, running 120+ days:
```bash
python3 -c "import json; P=json.load(open('/tmp/stringers-ads/index_v2.json'))['paid']; [print(a['rid'], f\"{a['days']}d\", a['cat'], a['app'], a['vr'], sep=' | ') for a in P if a['tier']=='faceless' and not a['ip'] and a['days']>=120][:15]"
```

Then read **2–4 matching full teardowns** directly via `curl -s`:
```bash
curl -s https://stringers.io/en/ads/reports/<rid>.md
```

**Raw media (only if visual pacing/framing needs inspection — save to `/tmp/stringers-ads/`):**
- Social video: `https://stringers.io/ads-media/om/<id>.mp4`
- Social carousel slides: `https://stringers.io/ads-media/oc/<id>/slide_01.jpg` ...
- Paid Meta video: `https://stringers.io/media/mv/<id>.mp4`

**Mandatory Step 2 rule:** Always read **at least 2–4 actual `reports/<rid>.md` teardowns** before writing scripts or growth recommendations. Never fabricate benchmark metrics, hooks, or frame timings from memory.

---

## Step 3 — Deliver candid, shootable growth outputs

Never output generic brochure copy ("Tired of X? Meet App Y! Download now!"). Structure your deliverable for real execution:

1. **Cited real benchmarks**: list the 2–4 teardowns you actually read (`rid`, App name, views & like rate or days live, est. revenue, source type, and the exact micro-craft detail adapted).
2. **Honest trap warnings**: if a high-view social benchmark has `boost: true` or suspiciously low engagement (<0.5% like rate), explicitly call out **what to borrow (e.g., screen-recording skeleton)** vs **what NOT to trust (the inflated view count)**.
3. **Concrete shootable deliverable**:
   - **For Video**: **1 Shared Core Demo (seconds 3–18)** showing the real app UI + **3–5 Swappable First-3-Second Hooks (seconds 0–3)** with exact visual frame, verbatim on-screen text, spoken line / audio cue, and closing CTA.
   - **For Photo Carousels (`c_...`)**: exact **Slide-by-Slide Outline (Slides 1–6+)** specifying visual composition, exact text overlay per slide, where the app first enters (often slide 3–5, not slide 1), and save/share trigger.
   - **Distribution & Execution Note**: specify whether the pattern fits a single founder account, low-follower test/matrix account, creator seeding, or Meta paid testing.
4. **Compliance & craft floor**: never copy a reference's brand, celebrity/IP likeness, copyrighted audio, or fake features the user's app cannot actually deliver.
