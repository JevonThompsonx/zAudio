import 'package:dio/dio.dart' show CancelToken;
import 'package:flutter_test/flutter_test.dart';
import 'package:zaudio/api/abs/abs_api.dart';
import 'package:zaudio/features/ai/logic/recap.dart';
import 'package:zaudio/features/ai/logic/tiers.dart';

import '../../../fakes/fake_recap.dart';
import '../../../helpers/init_globals.dart';

PlaybackSession _session(List<AudioTrack> tracks) => PlaybackSession(
  id: 'session-1',
  userId: 'user-1',
  libraryId: 'library-1',
  libraryItemId: 'item-1',
  mediaType: .book,
  duration: const Duration(minutes: 20),
  startedAt: DateTime(2026),
  updatedAt: DateTime(2026),
  audioTracks: tracks,
);

void main() {
  setUpAll(initGlobals);
  tearDownAll(disposeGlobals);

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

  test('the track and the place within it are picked', () {
    final session = _session(const [
      AudioTrack(
        index: 0,
        startOffset: Duration.zero,
        duration: Duration(minutes: 6),
        title: 'One',
        contentUrl: 'https://abs.example/one/playlist.m3u8',
      ),
      AudioTrack(
        index: 1,
        startOffset: Duration(minutes: 6),
        duration: Duration(minutes: 8),
        title: 'Two',
        contentUrl: 'https://abs.example/two/playlist.m3u8',
      ),
    ]);

    final track = recapTrack(session, const Duration(minutes: 7, seconds: 30));

    expect(track.url, 'https://abs.example/two/playlist.m3u8');
    expect(track.within, const Duration(minutes: 1, seconds: 30));
  });

  test('a session without audio cannot be cut', () {
    expect(
      () => recapTrack(_session(const []), const Duration(minutes: 1)),
      throwsA(isA<AiException>()),
    );
  });

  group('cutting the audio', () {
    ApiClient client(FakeRecapServer server) => ApiClient(
      baseUrl: Uri.parse('https://abs.example'),
      interceptors: [server],
    );

    test('an already cancelled recap asks for no pieces', () async {
      final server = FakeRecapServer(segmentStatus: 404);
      final cancel = CancelToken()..cancel();

      await expectLater(
        RecapAudio(client(server))
            .fetch('item-1', const Duration(seconds: 4), cancel: cancel),
        throwsA(isA<AiCancelled>()),
      );
      expect(server.segmentRequests, 0);
    });

    test('a cancelled wait for a missing piece stops at once', () async {
      final server = FakeRecapServer(
        segmentStatus: 404,
        cancelAfter: const Duration(milliseconds: 50),
      );
      final cancel = CancelToken();
      final watch = Stopwatch()..start();

      await expectLater(
        RecapAudio(client(server))
            .fetch('item-1', const Duration(seconds: 4), cancel: cancel)
            .timeout(const Duration(seconds: 2)),
        throwsA(isA<AiCancelled>()),
      );
      expect(watch.elapsedMilliseconds, lessThan(1000));
      expect(server.segmentRequests, 1);
    });

    test('a failed close keeps the audio that was fetched', () async {
      final server = FakeRecapServer(closeStatus: 500);

      final bytes = await RecapAudio(client(server))
          .fetch('item-1', const Duration(seconds: 4));

      expect(bytes, [0x47, 1, 2]);
      expect(server.closeRequests, 1);
    });

    test('a failed close keeps the error that came before it', () async {
      final server = FakeRecapServer(segmentStatus: 403, closeStatus: 500);

      await expectLater(
        RecapAudio(client(server)).fetch('item-1', const Duration(seconds: 4)),
        throwsA(isA<ApiException>().having((e) => e.statusCode, 'status', 403)),
      );
      expect(server.closeRequests, 1);
    });
  });
}
