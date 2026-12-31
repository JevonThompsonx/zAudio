import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:zaudio/app/config/glass.dart';
import 'package:zaudio/app/config/theme.dart';

double _contrast(Color a, Color b) {
  final la = a.computeLuminance();
  final lb = b.computeLuminance();
  final hi = la > lb ? la : lb;
  final lo = la > lb ? lb : la;
  return (hi + 0.05) / (lo + 0.05);
}

void main() {
  for (final brightness in Brightness.values) {
    final scheme = ColorScheme.fromSeed(
      seedColor: appPrimaryColor,
      brightness: brightness,
      dynamicSchemeVariant: .fidelity,
      surface: getSurfaceColor(appPrimaryColor, brightness),
    );

    test('text stays readable on every glass surface, ${brightness.name}', () {
      final glass = GlassPalette.from(scheme);
      for (final under in glass.backdrop) {
        for (final fill in [glass.cardFill, glass.barFill]) {
          final shown = Color.alphaBlend(fill, under);
          expect(_contrast(scheme.onSurface, shown), greaterThanOrEqualTo(4.5));
          expect(
            _contrast(scheme.onSurfaceVariant, shown),
            greaterThanOrEqualTo(4.5),
          );
        }
      }
    });

    test('glass theme lets the backdrop through, ${brightness.name}', () {
      final base = ThemeData(colorScheme: scheme);
      final material = applyZLook(base, liquidGlass: false);
      final glass = applyZLook(base, liquidGlass: true);

      expect(material.scaffoldBackgroundColor.a, 1);
      expect(glass.scaffoldBackgroundColor.a, 0);
      expect(material.cardTheme.color!.a, 1);
      expect(glass.cardTheme.color!.a, lessThan(1));
      expect(glass.appBarTheme.backgroundColor!.a, 0);
    });
  }
}
