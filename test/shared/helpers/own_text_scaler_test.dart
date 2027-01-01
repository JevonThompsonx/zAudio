import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:zaudio/shared/helpers/own_text_scaler.dart';

void main() {
  double size(double phone, double own) => OwnTextScaler.on(
    TextScaler.linear(phone),
    TextScaler.linear(own),
  ).scale(10);

  test('the size of the phone and of the app both count', () {
    expect(size(1, 1), 10);
    expect(size(1, 1.5), 15);
    expect(size(1.5, 1), 15);
    expect(size(1.5, .8), closeTo(12, .001));
  });

  test('ends at twice the size', () => expect(size(2, 2), 20));

  test('equal ones do not rebuild the app', () {
    TextScaler make() =>
        OwnTextScaler.on(const TextScaler.linear(1.3), const .linear(1.2));
    expect(make(), make());
  });

  testWidgets('a new size on the phone counts at once', (tester) async {
    addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
    await tester.pumpWidget(
      MaterialApp(
        builder: (context, child) => MediaQuery(
          data: MediaQuery.of(context).copyWith(
            textScaler: OwnTextScaler.on(
              MediaQuery.textScalerOf(context),
              TextScaler.noScaling,
            ),
          ),
          child: child!,
        ),
        home: const Center(child: Text('hello')),
      ),
    );
    final before = tester.getSize(find.text('hello'));

    tester.platformDispatcher.textScaleFactorTestValue = 2;
    await tester.pump();

    expect(tester.getSize(find.text('hello')), before * 2);
  });
}
