# Typography, Spacing & Card Geometry

## 1. Visual Hierarchy (1 – 2 – Rest Rule)
Prevent cluttered cards or hero sections by enforcing strict scale contrast:
- **1 Big:** Dominant focal point (hero visual or primary headline).
- **1 or 2 Medium:** Secondary anchors (title, price, primary CTA).
- **Rest Small:** Supporting metadata, labels, muted descriptions.

## 2. Leading (`line-height`) Scale
Never leave `line-height` on browser `normal`/auto:
- **Display / Large Headings (`64px+`):** `0.9` – `1.0`
- **Subheadings (`24px–40px`):** `1.0` – `1.25`
- **Section Titles / Intro Copy:** `1.25` (`125%`)
- **Body Paragraphs:** `1.5` (`150%`; adjust to `1.3`–`1.4` for tight bullet lists or fonts with very large x-height)

## 3. Typeface Selection Anatomy Checklist
Before committing to a font, micro-test it at `12px–14px`:
- **x-height & Ascenders:** Tall, balanced lowercase letters keep small UI labels legible.
- **Descenders (`g`, `p`, `y`):** Check they don't collide across tight multi-line copy.
- **Open Counters (`o`, `e`, `a`):** Ensure inner spaces remain open at small sizes.
- **Kerning:** Inspect real letter pairs in headings and numbers.

## 4. Five Rules for Perfect UI Cards
1. **8pt Grid:** Snap dimensions, gaps, and spacing to multiples of `8px`.
2. **Consistent Padding:** Use uniform padding on all sides (e.g., `24px`) so content breathes.
3. **Clear Hierarchy:** Visual/image → bold title → muted grey details.
4. **Concentric Border Radius:** Always calculate nested radii instead of guessing:
   ```css
   .card-outer {
     --inner-r: 12px;
     --pad: 24px;
     padding: var(--pad);
     border-radius: calc(var(--inner-r) + var(--pad)); /* 36px */
   }
   .card-inner {
     border-radius: var(--inner-r); /* 12px */
   }
   ```
5. **One Primary Action:** Keep 1 clear primary CTA button instead of 3 competing buttons.

## 5. Pill Button Optical Alignment (`border-radius: 999px`)
Symmetric horizontal padding on pill buttons with an icon + label makes the icon look off-center and the text side look cramped because rounded ends remove corner area ($r \cdot (1 - \pi/4)$).
- Give the icon a square `1lh × 1lh` box so it sits concentrically inside the rounded cap.
- Compensate the text side's `margin-inline-end` using `calc(var(--r) + (1 - pi / 4) * var(--r) / var(--pill))` (or slightly asymmetric padding such as `8px 16px 8px 8px` when icons are round).

## 6. CSS Units Cheat Sheet (`rem`, `%`, `px`, `vw`, `em`)
Stop using `px` for everything—choose units by intent and accessibility:
- **`rem` → Font sizes & spacing:** Follows the root `html` font size, always predictable, and scales when users enlarge their browser font size (accessibility).
- **`%` → Layouts & widths:** Follows the parent container cleanly without overflowing small screens.
- **`px` → Borders & shadows:** Fixed hairline details only (avoid `px` for `font-size` or large fixed container widths).
- **`vw` (or `dvh`/`svh`) → Full-screen sections:** Follows viewport dimensions.
- **`em` → Button padding & media-query breakpoints:** Scales proportionally with the element's own font size (watch out: nesting `em` on `font-size` compounds multiplicatively).

## 7. Responsive Grid Baseline (8pt Grid)
Use this starting baseline (adapt as needed for content-specific layouts):

| Breakpoint | Columns | Margin | Gutter |
| :--- | :--- | :--- | :--- |
| **Phone** | `4` | `16px` | `16px` |
| **Tablet** | `8` | `32px` | `24px` |
| **Desktop** | `12` | `auto` (centered max-width) | `24px` |

Keep gutters aligned to the 8pt grid (`16px`, `24px`) and center body content with generous margins on wide desktop screens.
