# CoreFlow Companion — HyperOS 4 Design Direction

**Status:** foundation on `design/hyperos-4-companion`  
**Scope:** Android Companion UI only. Engine, daemon protocols, feature semantics, privilege handling and mutation policy remain unchanged.

## Goal

Move the Companion away from the recent Apple/Nothing visual language and toward an original HyperOS-inspired Android system companion. The product remains CoreFlow, not a Xiaomi application. No Xiaomi proprietary source, icon pack, artwork, branding, or private assets are redistributed.

## Visual specification

- Canvas: dark `#101114`, light `#F5F6F8`.
- Accent: blue `#3482F6` light / `#4D9CFF` dark, reserved for primary/active states.
- Surfaces: restrained elevation, 22 dp base card radius and 15 dp control radius.
- Settings rows: 38 dp semantic icon containers, 16–18 dp insets, title/summary/value hierarchy and hairline dividers.
- Typography: neutral system typography, 14–15 sp titles and 12 sp support copy.
- Motion: short Compose-native transitions; respect animator scale and lifecycle.
- Accessibility: preserve readable labels, contrast, semantics and touch targets. Color is not the only state signal.
- Performance: avoid per-frame backdrop blur/shader work on static cards; bound recompositions and allocations.

## Screen mapping

| Screen | Treatment |
|---|---|
| Home | Device/engine status hero; concise performance and thermal summaries |
| Control Hub | Grouped setting categories, semantic icons and verified support states |
| Apps | Search-first list and readable per-app tuning summaries |
| System | Device/engine information grouped as system settings |
| Live / Pro | Dense technical telemetry with explicit units and readable charts |
| About / Studio | Neutral settings hierarchy; advanced tools remain separate |

## Non-goals

- Do not change CoreFlow control logic or capability discovery.
- Do not infer hardware support from UI state.
- Do not show unavailable controls as disabled hardware controls.
- Do not claim official HyperOS integration or Xiaomi affiliation.
- Do not globally replace names/identifiers or engine contracts.

## Rollout

1. Land palette and component primitives.
2. Migrate navigation shell and top-level scaffolds.
3. Migrate Home and Control Hub shared rows/cards.
4. Migrate Apps, System, Live, About and Studio in focused commits.
5. Run Compose builds/UI tests and inspect light/dark screenshots across display sizes.

The current branch starts with step 1. Screen migration is intentionally incremental to preserve compilability and engine behavior.
