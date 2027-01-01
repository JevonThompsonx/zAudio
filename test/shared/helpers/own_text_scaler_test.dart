import 'package:flutter/painting.dart';
import 'package:flutter_test/flutter_test.dart';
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
}
