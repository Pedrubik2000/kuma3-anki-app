# Product

<!-- impeccable:product-schema 1 -->

## Platform

android

## Users

- **Public release users** (primary): anyone installing kuma3 from the GitHub releases (directly or through Obtainium), studying on an Android phone or tablet in short daily sessions.
- **The maintainer**: builds, tests and releases kuma3; tests on a tablet and a phone.

## Product Purpose

kuma3 is a personal AnkiDroid build (2.26.0alpha2) on the JSchoreels FSRS-7 fork of Anki, with the fork's RWKV recall model running on the phone (RWKV-Instant review queue, RWKV forecast, recall chart) and a few deck list extras: Memory Forest, the Anki Leaderboard (Shige's add-on server), time studied per deck, lofi music.

## Positioning

The only AnkiDroid with on-device RWKV-Instant + FSRS-7 scheduling.

## Operating Context

- Native Kotlin screens (deck list, reviewer, browser, dialogs) in AnkiDroid's day themes (Light, Plain, E-Ink) and night themes; backend web pages (deck options, statistics, card info, congrats, import, image occlusion) get `assets/kuma3/pages.css`, injected by `PageWebViewClient`.
- Phone first (Pixel-class, 1080 px wide, DPR ~2.6), tablet second. Touch only.
- Reviews are one-handed and quick; settings pages (deck options) are visited rarely but decide where limits and schedulers are saved.
- Releases: GitHub Actions builds `kuma3-dev` on every push to `rwkv`; test releases `v<n>-pre<k>` (pre-release, English notes); numbered releases with English + Spanish notes in `kuma3/release-notes/`.

## Capabilities and Constraints

- Backend pages are styled only through Anki CSS variables and a few generic elements, so a backend update degrades the look instead of breaking a page.
- Extras must never touch scheduling, undo or sync.
- Upstream changes stay minimal (one-line hooks in existing screens); the AnkiDroid AI_POLICY applies to anything sent upstream.

## Brand Commitments

- Name: **kuma3** (lowercase).
- Release notes are plain and specific, English then Spanish. A personal build, shared as is; never imply endorsement by AnkiDroid, Anki, the FSRS-7 fork or the leaderboard add-on.

## Evidence on Hand

- Release notes `kuma3/release-notes/kuma3-<n>.md`.
- No user counts, testimonials or metrics exist; do not invent them.

## Product Principles

1. Reps first: every screen should get the user into reviews or back out of them faster.
2. Extras never cost data: no feature may risk the collection, scheduling, undo or sync.
3. Stock AnkiDroid looks stay first-class: extras follow the current theme.
4. Phone first: decisions are made at phone width, one-handed.

## Accessibility & Inclusion

- WCAG AA contrast for text and controls on light themes (release 15 set 4.5:1 for counts and forecasts).
- Touch targets at least 24 px, and 32-44 px for controls that change settings.
- Controls keep their accessible names and states (aria-pressed tabs, labelled radios, named buttons).
