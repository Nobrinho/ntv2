# UX Patterns, Navigation & Microcopy

## 1. Nineteen UX & Micro-Interaction Principles
1. **Visual stability:** Reserve space (`aspect-ratio`, skeletons) so nothing jumps while loading (zero CLS).
2. **Shared element transition:** Tapped card expands smoothly into the detail page.
3. **Chunking:** Split long numbers (cards, phones, OTPs) into readable groups.
4. **Direct manipulation:** Dragged items track the finger/cursor 1:1.
5. **User control & freedom:** Provide an **Undo** action for destructive/accidental changes.
6. **Odometer effect:** Roll numeric counters smoothly when values change.
7. **Menu aim:** Use safe-triangle / slight hover intent so diagonal pointer moves don't close submenus.
8. **Skeleton screens:** Scope skeletons to **individual sections/cards** (never the entire app screen, which feels slower), and match shimmer direction to reading direction (LTR/RTL).
9. **Elevation:** Dragged or active items lift with shadow/scale.
10. **Scrim:** Dim background content behind modals/drawers.
11. **Shape morphing:** Morph the clicked button itself into a spinner and then a checkmark rather than swapping unrelated UI.
12. **Illusion of completeness:** Slightly clip the edge of the last visible item in horizontal lists to signal scrollability.
13. **Inline validation:** Validate fields as the user types/blurs, not after submit.
14. **Inertial scrolling:** Allow natural momentum decay on flicks.
15. **Change blindness:** Animate state updates so the user notices what changed.
16. **Progressive disclosure:** Hide advanced/rare options behind toggles or accordions.
17. **Common fate:** Elements that move together are perceived as one group.
18. **Visibility of system status:** For long operations, show real progress (`20% • ~10s left`), not just an infinite spinner.
19. **Toast stacking:** Stack notifications so the latest one appears cleanly on top.

## 2. Button Hierarchy, States & Confirmation Modals
- **One Primary per Viewport:** Never put two solid primary buttons side-by-side (e.g., `Sign in` + `Sign up`). Use **Ghost** for returning/secondary actions and **Primary** for the main conversion action.
- **Primary vs. Cancel:** Never give `Cancel` the same width or a bright solid red fill that competes with `Save`/`Confirm`. Make the primary action wider/solid, and keep `Cancel`/`Back` the same height, narrower, and subtle (`ghost`/`soft`).
- **Complete Interaction States:** A button is never finished until **hover, active/press, loading, disabled, and confirmation feedback** (e.g., `"Copied!"` on copy actions) are designed. Avoid mysterious disabled buttons—if an action is disabled, make the reason obvious nearby or allow clicking to show inline guidance.
- **Confirmation Modals (`Verb + Noun`):** Never write `"Are you sure?"` + `"YES"`.
  - Title: `"Delete file?"` / `"Remove member?"`
  - Body: Name the exact target (`"This will permanently delete 'Project brief.pdf'. This action cannot be undone."`)
  - Buttons: `Cancel` (secondary) + `Delete file` (destructive, matching the title verb+noun).

## 3. Checkout & Form UX (4 Rules)
1. **One column:** Stack fields vertically to avoid eye zigzagging.
2. **Labels above:** Always keep persistent labels above inputs (placeholders disappear on typing).
3. **Errors inline:** Show immediate inline validation feedback.
4. **Specific CTA:** Show the exact action and price on the button (e.g., `🔒 Pay $49.00` instead of `Continue`).

## 4. Notification Badges & Selection Cards
- **Notification Badges:** Cap at `99+`; pin to the corner (`position: absolute`) so the icon never shifts; use a **dot** for *"something changed"* vs. **number** for *"quantity matters"*; clear on open; animate only when it matters.
- **Selection Option Cards:** Highlight the active option with a crisp solid border, pair title + capacity + ETA + concise microcopy, and use price anchoring (strikethrough original price).

## 5. Mobile Navigation & Pagination Patterns
- **8 Mobile Navigation Patterns:** Tab bar (primary views), Drawer (deep secondary nav), Floating pill, Top tabs (sub-views), Bottom sheet (contextual actions), Speed dial (FAB `+` actions), Full-screen menu, Command search (`Cmd+K`).
- **8 Pagination Patterns:** Dots / Pill (onboarding & short carousels), Counter `2 / 4` (photo viewers), Stories (auto-play segments), Load more (user-controlled long lists), Infinite scroll + skeletons (feeds), Page numbers `< 1 2 3 4 >` (search results), Thumbnails (galleries).

## 6. Foundational Laws & First Impressions
- **Jakob's Law:** Place controls where users already expect them (e.g., cart in top-right on desktop).
- **Tesler's Law:** Absorb inherent complexity in the system (smart defaults, automation) rather than exposing it to the user.
- **First-Screen / Preloader UX:** Balance visual personality above the fold with mobile responsiveness, fast LCP, and SEO—never let a heavy preloader block content longer than the content itself.

## 7. Trustworthy File Upload & Mobile Feedback Patterns
- **Honest Upload UX:** Never show a mystery spinner (`"Uploading..."`) for file uploads. Show the **file name**, **file size** (e.g., `48 MB`), and a **real percentage progress bar** so the upload feels trustworthy instead of frozen.
- **9 iOS / Mobile Feedback Patterns:** Dynamic Island, Live Activity, HUD, Action Sheet, Swipe Actions, Haptic Feedback, Jiggle Mode, Symbol Effect, and Shake to Undo.

## 8. Twenty Motion & UX Laws (Disney + Laws of UX)
1. **Squash & stretch:** Subtle squish/stretch gives physical weight to motion.
2. **Anticipation wind-up:** A tiny pull-back before a big move signals intent.
3. **Staging the focus:** Direct the eye to one thing at a time.
4. **Pose to pose:** Define key states/poses and let easing/keyframes interpolate cleanly.
5. **Follow through:** Secondary parts settle slightly after the main container stops.
6. **Slow in & slow out:** Use easing curves—never linear/constant speed for UI elements.
7. **Moving in arcs:** Move along natural curves rather than rigid straight lines.
8. **Secondary action:** A subtle flourish that supports the primary action without distracting.
9. **Snappy timing (`< 300ms`):** Keep standard UI transitions under `300ms` so the interface feels responsive.
10. **Exaggerated feedback:** Push micro-feedback slightly past reality so key moments land.
11. **Solid drawing in 3D:** Give flat surfaces subtle depth and volume (elevation, shadows, perspective).
12. **Overall appeal:** Polish every small detail cohesively.
13. **Fitts's law:** Bigger, closer targets are faster and easier to hit.
14. **Bigger hit areas:** Make the interactive hit area larger than the visual icon/button (`min 44×44px` on touch).
15. **Hick's law:** Fewer choices lead to faster decisions.
16. **Miller's law:** People hold ~7 items in working memory—chunk information.
17. **Doherty threshold (`< 400ms`):** Respond within `400ms` (optimistic UI / feedback) or the app feels slow.
18. **Postel's law:** Accept messy user input, normalize and return clean output.
19. **Jakob's law:** Users expect your app to work like the apps they already know.
20. **Frequency of use:** The more often a control is used, the less it should animate.

## 9. Twenty Ways to "Unslop" AI Designs
Run this quick polish pass to remove generic "AI-generated UI" tells:
1. **Delete filler badges** (no decorative `"✨ AI Powered"` / `"New"` pills everywhere).
2. **Drop redundant labels** (don't repeat what the section/input already makes obvious).
3. **Unitalicize random words** (avoid overused italic serif accent words in headings).
4. **Mono only where needed** (reserve monospace for code, IDs, shortcuts, and tabular data).
5. **Use a design system** (consistent spacing, radii, and semantic tokens).
6. **Show the actual product** (replace generic 3D spheres/blobs with real UI previews).
7. **Enlarge the main feature** (make the primary value proposition dominant).
8. **Group with spacing** (use proximity/whitespace instead of wrapping everything in borders).
9. **Make headlines specific** (concrete outcomes over vague slogans like *"Curiosity, meet clarity"*).
10. **Emphasize the CTA** (clear visual weight on the main action).
11. **Add an accent colour** (apply the 10% accent rule intentionally).
12. **Keep icons consistent** (one icon family, uniform stroke weight and style).
13. **Remove embellishments** (strip unnecessary glows, dividers, and decorative dots).
14. **Inner radius = outer - padding** (keep nested corners concentric).
15. **Improve text contrast** (ensure muted labels still pass WCAG contrast).
16. **Wrap headlines properly** (use `text-wrap: balance;` to avoid orphan words).
17. **Align by eye, not pixels** (apply optical alignment for icons, play triangles, and pill ends).
18. **Use `tabular-nums`** (`font-variant-numeric: tabular-nums;` for prices, counters, and timers).
19. **Add loading states** (skeletons/progress for async states).
20. **Animate useful feedback** (e.g., CTA morphing to `ADDED ✓` on click).

## 10. Toast vs. Banner Rule
- **Just happened? → Toast:** Confirms an immediate action (`Email archived | Undo`). Auto-fades, offers at most 1 action, and missing it costs nothing. **Never put critical errors in a toast.** (Use `aria-live="polite"` for accessibility, and avoid toasts when magnification/screen-reader users cannot afford to miss the message.)
- **Still true? → Banner:** Communicates a persistent state until resolved (`You're offline — Dismiss | Retry`). Pinned at the top, non-blocking, stays visible until fixed or dismissed.

## 11. Modal Overlay Types: Dialog vs. Alert vs. Confirmation
Choose the right overlay semantics instead of treating every popup as a generic modal:
- **Dialog (Informar):** Non-critical info or feature discovery (e.g., *"Novo recurso disponível"* + *"Ver novidades"*, dismissible via `×` or backdrop click).
- **Alert Dialog (Alertar):** Interrupts for a critical/destructive decision (e.g., *"Excluir relatorio.pdf?"*, requires explicit `Cancelar` or destructive `Excluir`—avoid accidental backdrop dismiss).
- **Confirmation Dialog (Confirmar):** Confirms pending state/settings changes before applying or discarding.
