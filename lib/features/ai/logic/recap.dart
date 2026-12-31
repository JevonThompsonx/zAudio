import 'dart:typed_data';

import 'package:dio_cache_interceptor/dio_cache_interceptor.dart';
import 'package:zaudio/api/abs/abs_api.dart';

/// Audio that is read once has no place in the HTTP cache.
final _noCache = const CacheOptions(store: null, policy: .noCache).toExtra();

/// How much of the story is read back.
const recapLength = Duration(minutes: 3);

const recapPrompt =
    'These are the last minutes someone heard of an audiobook. In at most '
    'four sentences, say who is there and what was happening, so they can go '
    'on listening. Use only this text. Do not guess what comes next.';

/// The pieces of an HLS playlist that cover [back] up to [position].
List<String> segmentsBefore(
  String playlist, {
  required Duration position,
  Duration back = recapLength,
}) {
  final to = position.inMilliseconds / 1000;
  final from = to - back.inMilliseconds / 1000;
  final picked = <String>[];
  var start = 0.0;
  var length = 0.0;
  for (final line in playlist.split('\n').map((l) => l.trim())) {
    if (line.startsWith('#EXTINF:')) {
      length = double.tryParse(line.substring(8).split(',').first) ?? 0;
    } else if (line.isNotEmpty && !line.startsWith('#')) {
      if (start < to && start + length > from) picked.add(line);
      start += length;
    }
  }
  return picked;
}

/// Asks Audiobookshelf to cut the audio that was heard last. The server
/// converts it to small pieces, so this works for every file format.
class RecapAudio {
  new(this._client);

  final ApiClient _client;

  Future<Uint8List> fetch(String itemId, Duration position) async {
    final session = await ItemApi(_client).createSession(
      libraryItemId: itemId,
      params: const PlayItemRequestParams(
        forceTranscode: true,
        mediaPlayer: 'recap',
        supportedMimeTypes: [],
        // Its own device, so that it does not end what is playing.
        deviceInfo: ClientDeviceInfo(
          deviceId: 'zaudio-recap',
          clientName: 'zAudio',
        ),
      ),
    );
    try {
      final url = session.audioTracks!.single.contentUrl;
      final folder = url.substring(0, url.lastIndexOf('/'));
      final playlist = await _client.request<String>(
        url,
        method: .get,
        responseType: .plain,
        extra: _noCache,
      );
      final audio = BytesBuilder(copy: false);
      for (final name in segmentsBefore(playlist.data!, position: position)) {
        audio.add(await _segment('$folder/$name'));
      }
      return audio.takeBytes();
    } finally {
      // Closed without a sync, so the place in the book stays as it is.
      await _client.request<Object?>(
        ApiRoutes.sessionClose(session.id),
        method: .post,
      );
    }
  }

  /// A piece is made when it is first asked for, so it may take a moment.
  Future<Uint8List> _segment(String path) async {
    for (var attempt = 0; ; attempt++) {
      try {
        final response = await _client.request<Uint8List>(
          path,
          method: .get,
          responseType: .bytes,
          extra: _noCache,
        );
        return response.data!;
      } on ApiException catch (e) {
        // Audiobookshelf answers 404 until the piece is written.
        if (e.statusCode != 404 || attempt == 20) rethrow;
        await Future<void>.delayed(const Duration(milliseconds: 500));
      }
    }
  }
}
