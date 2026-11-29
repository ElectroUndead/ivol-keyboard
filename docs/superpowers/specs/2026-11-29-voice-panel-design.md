# Two-slot voice panel

Date: 2026-11-29

## Intent

The microphone must read as a wide toolbar panel spanning two icon cells, not as a larger floating glyph. The current control is already 104dp wide, but its default background is transparent and its recording state shrinks to a circle.

## Goals

- Make the microphone panel visibly span its full 104dp width at rest.
- Keep the microphone glyph centered.
- Keep the pressed and recording states within the same two-slot footprint.
- Preserve the current IME behavior, content description, and touch target.

## Non-goals

- Do not change toolbar layout or microphone behavior.
- Do not introduce a new palette, animation, or icon.
- Do not modify unrelated keyboard keys or user files.

## Constraints

- Use existing IVOL color and dimension resources so light and dark themes follow the same source of truth.
- Match the existing key silhouette: 4dp corners and the current thin bottom shadow.
- Add a 1dp `ivol_t_icon` outline so the panel boundary remains identifiable against the toolbar background. The neutral fill alone measures below 3:1 in both themes, while the icon itself has strong contrast.
- Keep the change limited to the voice drawable and instrumented regression coverage.
- No emoji or em/en dashes in new UI, code, comments, or documentation.

## Approaches considered

1. Neutral key panel, chosen. It uses the existing key color at rest, pressed key color on press, and accent color while recording. This makes the width obvious without turning voice input into a permanent accent.
2. Permanent accent panel. More prominent, but it competes with the rest of the toolbar.
3. Circle or pill. Already used for recording, but it does not communicate two icon cells and shrinks the visible control.

## Design

- Default: full-width rounded rectangle using `ivol_t_key`, with `ivol_t_key_shadow` below `ivol_key_shadow_height`.
- Pressed: the same panel using `ivol_t_key_pressed`.
- Recording: the same full-width panel using `ivol_t_accent`.
- Outline: 1dp `ivol_t_icon` on the neutral default and pressed panels. The recording panel already has strong boundary contrast and keeps the existing on-accent icon treatment.
- Radius: `ivol_key_corner_radius`.
- Layout width remains `ivol_toolbar_voice_width` (104dp), with `scaleType=center` unchanged.

Taste preflight:

- Domain: Android keyboard.
- Audience and tone: everyday users, calm and functional.
- Mood: precise.
- Motion depth: subtle state feedback only.
- Layout family: existing toolbar strip with one wider action at the end.
- Reference anchor: existing IVOL keyboard keys and theme tokens.

## Verification

1. Add an instrumented test that draws the voice background and measures its visible horizontal span in default, pressed, and selected states. It must fail on the current transparent/shrunken backgrounds.
2. Implement the drawable change only after observing that failure.
3. Run JVM tests and assemble both APKs.
4. Reinstall on MuMu and run the new instrumented test plus the existing top-bar test.
5. Capture and inspect screenshots in light and dark themes. Confirm the default panel is clearly two slots wide and the pressed/selected states remain full width.
6. Measure the outline-to-toolbar and icon-to-panel contrast ratios from the resolved light and dark token values. Require at least 3:1 for the panel boundary and icon.
7. Report the actual test output, measured ratios, and screenshot evidence.
