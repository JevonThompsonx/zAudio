import 'package:flutter/scheduler.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:zaudio/app/providers/settings_provider.dart';
import 'package:zaudio/shared/widgets/marquee_text.dart';
import 'package:zaudio/shared/widgets/pulsing_dot.dart';
import 'package:zaudio/shared/widgets/waveform.dart';

void main() {
  Widget page(Widget child, {bool still = false, double scale = 1}) =>
      ProviderScope(
        overrides: [marqueeSpeedProvider.overrideWithValue(50)],
        child: MaterialApp(
          home: MediaQuery(
            data: MediaQueryData(
              disableAnimations: still,
              textScaler: TextScaler.linear(scale),
            ),
            child: Scaffold(body: Center(child: child)),
          ),
        ),
      );

  final moving = <String, Widget Function()>{
    'RandomWaveform': () => const RandomWaveform(),
    'SineWaveform': () => const SineWaveform(),
    'PulsingDot': () => const PulsingDot(),
  };
  for (final MapEntry(key: name, value: widget) in moving.entries) {
    testWidgets('$name moves, and stands still when asked', (tester) async {
      await tester.pumpWidget(page(widget()));
      await tester.pump(const Duration(seconds: 1));
      expect(SchedulerBinding.instance.transientCallbackCount, greaterThan(0));

      await tester.pumpWidget(page(widget(), still: true));
      await tester.pump(const Duration(seconds: 1));
      expect(SchedulerBinding.instance.transientCallbackCount, 0);

      await tester.pumpWidget(page(widget()));
      await tester.pump(const Duration(seconds: 1));
      expect(SchedulerBinding.instance.transientCallbackCount, greaterThan(0));
    });
  }

  const long = 'A very long title that does not fit in a narrow place at all';

  testWidgets('a long title scrolls, and is read once', (tester) async {
    await tester.pumpWidget(
      page(const SizedBox(width: 200, child: MarqueeText(long))),
    );
    await tester.pump(const Duration(seconds: 2));
    await tester.pump(const Duration(seconds: 1));
    expect(
      tester.state<ScrollableState>(find.byType(Scrollable)).position.pixels,
      greaterThan(0),
    );
    expect(find.bySemanticsLabel(long), findsOneWidget);
    await tester.pumpWidget(const SizedBox());
    await tester.pump(const Duration(seconds: 2));
  });

  testWidgets('a long title does not scroll when asked', (tester) async {
    await tester.pumpWidget(
      page(const SizedBox(width: 200, child: MarqueeText(long)), still: true),
    );
    await tester.pump(const Duration(seconds: 2));
    expect(find.byType(Scrollable), findsNothing);
    expect(find.text(long), findsOneWidget);
  });

  testWidgets('a title that fits only without large text scrolls', (
    tester,
  ) async {
    Widget title(double scale) => page(
      const SizedBox(width: 200, child: MarqueeText('Ten letters')),
      scale: scale,
    );
    await tester.pumpWidget(title(1));
    expect(find.byType(Scrollable), findsNothing);
    await tester.pumpWidget(title(2));
    await tester.pump();
    expect(find.byType(Scrollable), findsOneWidget);
    await tester.pumpWidget(const SizedBox());
    await tester.pump(const Duration(seconds: 2));
  });
}
