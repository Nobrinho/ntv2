# Colors, Gradients & Semantic Tokens

## 1. The 60-30-10 Color Rule
Guide the user's eye to what is clickable:
- **60% Primary (Neutral):** Page background and breathing room.
- **30% Secondary:** Structure, cards, borders, supporting text.
- **10% Accent (Loud/Impact):** Primary CTAs, active states, key highlights—answers *"where to click"*.

### Curated Reference Palettes (60% / 30% / 10%)
- **Organic Light (`Varanda`):** `#E8EAE6` / `#5C6B2E` / `#D43FD6`
- **Dark Weather (`Nimbo`):** `#0B1F2A` / `#A9CFE0` / `#FFE600`
- **Personal Finance (`Cofre`):** `#EFE4E1` / `#B8860B` / `#3F37C9`
- **Dark Tech (`TAKTO`):** Midnight Navy / `#ADC7E9` / `#FFC20D`
- **Storm Tech (`LOFTRA`):** Storm Grey / Matte Black / `#FF5F00`
- **Polar Edition:** Polar White / Glacier Blue / `#E4002B`
- **Gunmetal & Coral:** `#2C2F33` / `#BBC4B4` / `#FF4F4A`
- **Almond & Aubergine:** `#EEE4D1` / `#3A1F35` / Neon Lime
- **Cyber Crimson Hero:** `#080808` / `#C8C8CA` / `#D41514`
- **Sleek Coral Hero:** `#929DA7` / `#17181C` / `#FF4832`

## 2. Vibrant Gradients (3-Color Rule & `oklch`)
Two-color sRGB gradients between opposing hues (e.g., orange → blue) produce a dull, muddy gray midpoint. Fix it in one of two ways:
- **Method A (CSS `oklch` interpolation):** Preserves luminance and saturation automatically:
  ```css
  background: linear-gradient(to bottom in oklch, #ff6b00, #0066ff);
  ```
- **Method B (3-Color Stop):** Add a vibrant intermediate hue along the color wheel (e.g., orange → magenta → blue).

## 3. Semantic Design Token Naming
Name tokens by **element, priority, and state** so both developers and AI agents know where every token belongs:
- `color-bg` — Base page background
- `color-bg-surface` — Elevated cards, panels, modals
- `color-bg-fill` — Interactive button and badge fills
- `color-text` — Typography
- `color-border` — Dividers and strokes
- `color-icon` — Icon fills/strokes
