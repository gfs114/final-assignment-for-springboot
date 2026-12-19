# Empirical Research Reports Track (`stringers.io/research/` · `stringers.io/en/research/`)

Use this track when the user asks a **general indie-app decision question** — how to price, hard paywall or freemium, how much margin is left, is a niche still worth entering, which channel to bet on, how to get the first users with no budget, what gets apps rejected or removed — in Chinese or English, whether or not they mention Stringers.

The library is **84 bilingual (中文 + English) empirical research reports**, each independently recomputed from Stringers' own data — **550k apps, 11.19M reviews, 166 real-device onboarding / paywall flows, and the 4 ad libraries (Meta / Google / TikTok / Apple)** — and cross-checked against primary sources (RevenueCat, Superwall, Apple / Google documentation). Every report states its sample size, method, and limits. **Free, zero login, no API key.**

| Category | Reports | Typical questions |
|---|---|---|
| 选品与验证 Ideas & Validation | 8 | what a solo founder can still earn on, cloning a proven app, micro-niches, validating demand, how accurate revenue estimates are |
| 产品与设计 Product & Design | 5 | SwiftUI vs React Native vs Flutter, one-week MVP, AI-wrapper API cost & pricing, UI for non-designers, vibe coding |
| 变现与付费墙 Pricing & Paywalls | 6 | weekly / annual / lifetime pricing, hard paywall vs freemium, free-trial design, paywall A/B tests, web checkout vs Apple's cut, refunds & chargebacks |
| 获客与增长 Growth & Acquisition | 16 | first 1,000 users, TikTok organic, influencers, Meta / Apple Search / TikTok ads, CPI–ROAS payback, ASO, screenshots, SEO, Product Hunt, build in public, AI-search visibility |
| 过审与出海 Review & Global | 7 | rejection vs removal & appeals, guideline 4.3, privacy / kids / subscription compliance, Google Play 12 testers, Stripe vs Paddle, US LLC vs HK company, individual vs company account |
| 留存与退出 Retention & Exits | 7 | onboarding length, MRR-drop diagnosis, referral loops, app portfolios, quitting the day job, selling an app, real indie MRR |
| 垂直赛道 Verticals | 27 | AI companion, calorie / fitness, screen time, language & exam prep, tarot, VPN, finance, scanner / PDF, short drama, kids, sleep & faith, pets, dating, recipes, games, devtools, … |
| 风口与标杆 Pulse & Cases | 8 | net margin after store fees + AI + ads, the first 60 seconds, Cal AI / Quittr / ClearTok / mise teardowns, Q4 2026 market pulse |

## Two steps: `grep` the index → `read` the report

The bundled `scripts/research.py` (Python 3 standard library only) caches the index at `~/.cache/stringers/` for 6 hours and falls back to the cache when offline. `<skill-dir>` is the directory that holds this skill's `SKILL.md`.

**Step 1 — find the report.** Every report has a bilingual `description` written for search (the decision it answers + its headline finding + the words developers actually type). Pass **2–5 short keywords, Chinese and English mixed**, separated by spaces or `|` — not a full sentence:

```bash
python3 <skill-dir>/scripts/research.py grep "周卡 年卡 买断 pricing"
python3 <skill-dir>/scripts/research.py grep "hard paywall|freemium" --limit 5
python3 <skill-dir>/scripts/research.py grep "热量 calorie" --cat verticals     # --cat: category or sub-category, zh or en
python3 <skill-dir>/scripts/research.py list                                    # category overview; list --cat growth for titles
```

Results are ranked (title / slug hits outweigh description hits) and print `slug`, category, both titles, the description, and both URLs. Weak or empty result → retry once with synonyms; still nothing → say no report covers it and continue with [market.md](market.md) (`ask_anything`).

**Step 2 — read the 1–2 best matches** (do not answer from the one-line description alone):

```bash
python3 <skill-dir>/scripts/research.py read app-subscription-pricing                      # key findings + section outline (~2-5 KB)
python3 <skill-dir>/scripts/research.py read app-subscription-pricing --section 周订阅       # one section, by heading keyword
python3 <skill-dir>/scripts/research.py read hard-paywall-vs-freemium --lang en            # English report for an English question
```

The default output is the report's key-findings section plus an outline; pull one more `--section` when the user's question needs that detail. `--full` prints the whole report (20–75 KB) — rarely needed.

**Then answer:**

- Lead with the direct answer, backed by **the report's real figures and its sample size** (e.g. "63.4% of 101 real-device paywalls offer a weekly plan"). Quote only numbers that appear in the text you read; keep the report's own caveats (revenue figures are estimates; observational data is not an experiment).
- **Link the web page of every report you used** — it has the charts and screenshots: `https://stringers.io/research/<slug>/` for a Chinese answer, `https://stringers.io/en/research/<slug>/` for an English one (`read` prints the right link at the end).
- Reply in the user's language; for an English question read with `--lang en` so quotes and terms match.
- No `python3`? `curl -fsS https://stringers.io/research/index.tsv -o /tmp/stringers-research.tsv`, grep its last column (`description`), then `curl -fsS https://stringers.io/research/<slug>/index.md` (English: `/en/research/<slug>/index.md`).

## Research reports vs. live market data

| The user asks | Use |
|---|---|
| A general rule, benchmark, or go / no-go: pricing arithmetic, paywall type, margins, whether a niche is still open, channel playbooks, review & compliance pitfalls | **This track first** — zero login, one `grep` + one `read` |
| One specific app or competitor right now: its latest monthly revenue, live ads, recent 1–2★ reviews; today's breakout apps; a filtered list of apps or niches | [market.md](market.md) — live trial / API tools |
| Both ("is AI calorie tracking still open, and how is Cal AI doing this month?") | Report first for the pattern, then one live `get_app` / `search_apps` call for the current number |

Do not call the live API or `ask_anything` for a question a report already answers, and do not use a report as a substitute for a specific app's current numbers — reports are dated snapshots (the header line shows `published_at`).
