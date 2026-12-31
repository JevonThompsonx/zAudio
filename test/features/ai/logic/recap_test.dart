import 'package:flutter_test/flutter_test.dart';
import 'package:zaudio/features/ai/logic/recap.dart';

void main() {
  const playlist =
      '#EXTM3U\n'
      '#EXTINF:6,\nout-0.ts\n'
      '#EXTINF:6,\nout-1.ts\n'
      '#EXTINF:6,\nout-2.ts\n'
      '#EXTINF:6,\nout-3.ts\n'
      '#EXTINF:2.5,\nout-4.ts\n'
      '#EXT-X-ENDLIST\n';

  List<String> pick(int position, int back) => segmentsBefore(
    playlist,
    position: Duration(seconds: position),
    back: Duration(seconds: back),
  );

  test('only the pieces that were just heard are picked', () {
    expect(pick(19, 8), ['out-1.ts', 'out-2.ts', 'out-3.ts']);
  });

  test('nothing past the place, and nothing before the start', () {
    expect(pick(6, 60), ['out-0.ts']);
    expect(pick(0, 60), isEmpty);
    expect(pick(26, 3), ['out-3.ts', 'out-4.ts']);
  });
}
