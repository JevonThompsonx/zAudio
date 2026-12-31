import 'package:material_ui/material_ui.dart';
import 'package:zaudio/app/config/glass.dart';

const appPrimaryColor = Color(0xFF0D9488);
const appSlateColor = Color(0xFF0E1716);
const appWhiteColor = Color(0xFFF2FBF9);
const defaultInProgressColor = Color(0xFFF80F30);
const defaultCompletedColor = Color(0xFF0FF830);
const appYellowColor = Color(0xFFFFD60A);

Color? getSurfaceColor(Color appColor, Brightness brightness) =>
    brightness == .dark && appColor == appPrimaryColor ? appSlateColor : null;

/// The z family finish: a tinted page with lighter round cards, or Liquid Glass.
ThemeData applyZLook(ThemeData base, {required bool liquidGlass}) {
  final scheme = base.colorScheme;
  final glass = GlassPalette.from(scheme);
  const radius = BorderRadius.all(Radius.circular(20));
  final dark = scheme.brightness == .dark;

  return base.copyWith(
    scaffoldBackgroundColor: liquidGlass ? Colors.transparent : scheme.surface,
    cardTheme: CardThemeData(
      elevation: 0,
      color: liquidGlass
          ? glass.cardFill
          : dark
          ? scheme.surfaceContainer
          : scheme.surfaceContainerLowest,
      shape: RoundedRectangleBorder(
        borderRadius: radius,
        side: liquidGlass ? BorderSide(color: glass.rim) : BorderSide.none,
      ),
    ),
    navigationBarTheme: NavigationBarThemeData(
      backgroundColor: liquidGlass ? glass.barFill : scheme.surfaceContainer,
    ),
    pageTransitionsTheme: liquidGlass
        ? const PageTransitionsTheme(
            builders: {TargetPlatform.android: GlassPageTransitionsBuilder()},
          )
        : base.pageTransitionsTheme,
  );
}
