# Design system

The z family look on Storii's screens. Screens use theme roles, never raw colors.

- **Color:** the Material scheme is made from the app color, teal `#0D9488` by
  default. The owner can change it, or use wallpaper or cover colors.
- **Cards:** 20 dp corners, no shadow.
- **Liquid Glass:** off by default, under Appearance. A soft gradient behind each
  page, translucent cards with a light rim, a blurred bottom bar. Tokens in
  `lib/app/config/glass.dart`; `glass_test.dart` holds text at 4.5 to 1.
- **AI:** what a model did carries the spark icon and names where it ran. Rules
  carry the list icon. Nothing a model suggests is saved before a tap.
- **Icon:** a Z over sound bars, white on teal.
