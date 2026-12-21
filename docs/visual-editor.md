# Visual editor capabilities and boundaries

The Design studio opens parsed static XML layouts, creates local mockups, and supports popup-style previews. Select a component to change its label, width (fill/fit), padding, spacing, enabled state, typography, alignment and color. Drag controls to reorder them or use the Up/Down buttons for touch and keyboard access. Duplicate, remove, and insert are single-action commands. Switch between phone, tablet and wide preview widths without changing the underlying design.

Undo/redo history is kept separately for each open screen during the current editing session. Opening another screen and returning preserves that screen's history. Reset restores the original reconstructed model. Export generates a **new XML layout draft**, not an in-place modification of the installed APK.

## Important limitations

- Static XML reconstruction cannot reproduce runtime view hierarchies, Android themes, data binding, animations, native input method behavior or custom views.
- Preview widths are approximations, not pixel-accurate Android device emulation.
- Image elements remain placeholders and do not embed bitmap resources.
- Exported XML is a linear layout with fixed safe widget types. Popup appearance is represented by wrap-content height; showing the popup still requires host app code.
- Project backup behavior and native APK rebuild/signing are separate systems. No APK is modified simply by editing a visual preview.
- This branch intentionally does not alter Android core, Windows desktop or AI backend code.
- Tests, builds and CI were not run by request. Review and device validation remain necessary.
