import 'dart:ui';

import 'package:material_ui/material_ui.dart';

/// Colors for the Liquid Glass look, derived from the Material scheme so that
/// any app color tints both looks.
class GlassPalette {
  const new({
    required this.backdrop,
    required this.cardFill,
    required this.barFill,
    required this.rim,
  });

  /// Gradient stops behind every page.
  final List<Color> backdrop;
  final Color cardFill;
  final Color barFill;
  final Color rim;

  factory from(ColorScheme scheme) {
    final dark = scheme.brightness == .dark;
    Color tint(Color color) =>
        Color.alphaBlend(color.withValues(alpha: 0.14), scheme.surface);

    return GlassPalette(
      backdrop: [
        tint(scheme.primary),
        scheme.surface,
        tint(scheme.tertiary),
        tint(scheme.secondary),
      ],
      cardFill: Colors.white.withValues(alpha: dark ? 0.06 : 0.55),
      barFill: scheme.surface.withValues(alpha: 0.72),
      rim: Colors.white.withValues(alpha: dark ? 0.14 : 0.8),
    );
  }
}

class GlassBackdrop extends StatelessWidget {
  const new({required this.child, super.key});

  final Widget child;

  @override
  Widget build(BuildContext context) {
    final glass = GlassPalette.from(Theme.of(context).colorScheme);
    return DecoratedBox(
      decoration: BoxDecoration(
        gradient: LinearGradient(
          begin: .topLeft,
          end: .bottomRight,
          colors: glass.backdrop,
        ),
      ),
      child: child,
    );
  }
}

/// Blurs what is behind a floating bar.
class GlassBlur extends StatelessWidget {
  const new({required this.child, super.key});

  final Widget child;

  @override
  Widget build(BuildContext context) => ClipRect(
    child: BackdropFilter(
      filter: ImageFilter.blur(sigmaX: 24, sigmaY: 24),
      child: child,
    ),
  );
}

/// Gives each page its own backdrop, so that pages do not show through each
/// other while one slides over the other.
class GlassPageTransitionsBuilder extends PageTransitionsBuilder {
  const new();

  @override
  Widget buildTransitions<T>(
    PageRoute<T> route,
    BuildContext context,
    Animation<double> animation,
    Animation<double> secondaryAnimation,
    Widget child,
  ) => const FadeForwardsPageTransitionsBuilder().buildTransitions(
    route,
    context,
    animation,
    secondaryAnimation,
    GlassBackdrop(child: child),
  );
}
