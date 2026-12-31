import 'dart:typed_data';

import 'package:dio/dio.dart' show CancelToken, ResponseType;
import 'package:dio_cache_interceptor/dio_cache_interceptor.dart';
import 'package:zaudio/api/abs/abs_api.dart';
import 'package:zaudio/app/init.dart';
import 'package:zaudio/features/ai/logic/ai_reader.dart';
import 'package:zaudio/features/ai/logic/text.dart';
import 'package:zaudio/features/ai/logic/tiers.dart';
import 'package:zaudio/features/player/logic/session_extensions.dart';

/// Audio that is read once has no place in the HTTP cache.
final _noCache = const CacheOptions(store: null, policy: .noCache).toExtra();

/// How much of the story is read back.
const recapLength = Duration(minutes: 3);

/// What was heard, cut to what a model on the phone can take in. The end is
/// kept, because that is where the listener stopped.
AiPrompt recapPrompt(String heard) => AiPrompt(
  'You remind a listener where they stopped in an audiobook. Say in at most '
  'four short sentences who is there and what just happened. Tell it from '
  'outside, with names, never as "I". Use only the text given. Do not guess '
  'what comes next.',
  heard.length <= 4500 ? heard : heard.substring(heard.length - 4500),
);

enum RecapStage { audio, words, summary }

class Recap {
  const new(this.heard, {this.summary, this.tier, this.failure});

  /// The words that were spoken.
  final String heard;

  /// Null when no model could sum them up; [failure] then says why.
  final String? summary;
  final AiTier? tier;
  final String? failure;
}

/// Speech is only written down by the owner's server, so a recap needs it.
bool canRecap(AiReader reader) => reader.mayUseServer;

/// Sends nothing more once [cancel] is used.
Future<Recap> makeRecap(
  AiReader reader, {
  required Future<Uint8List> Function() audio,
  required void Function(RecapStage stage) onStage,
  required CancelToken cancel,
}) async {
  if (!canRecap(reader)) throw AiException(l10n.recapNotSetUp);
  void stopIfCancelled() {
    if (cancel.isCancelled) throw const AiCancelled();
  }

  final server = reader.server!;
  onStage(.audio);
  // The speech model loads while Audiobookshelf cuts the audio.
  final warm = server.warm(cancel: cancel);
  final sound = await audio();
  await warm;
  stopIfCancelled();
  if (!canRecap(reader)) throw AiException(l10n.recapNotSetUp);
  onStage(.words);
  final heard = (await server.transcribe(sound, cancel: cancel)).trim();
  stopIfCancelled();
  if (heard.isEmpty) return const Recap('');
  onStage(.summary);
  return summarize(heard, reader, cancel);
}

/// Asks a model to sum up words that were already written down. A new try can
/// ask again without sending the audio a second time.
Future<Recap> summarize(
  String heard,
  AiReader reader,
  CancelToken cancel,
) async {
  try {
    final result = await reader.read(
      recapPrompt(heard),
      (answer) => sentences(answer, 4),
      writes: true,
      cancel: cancel,
    );
    return Recap(heard, summary: result.value, tier: result.tier);
  } on TiersExhausted catch (e) {
    return Recap(heard, failure: '$e');
  }
}

/// The track that covers [position] and the offset within that track.
({String url, Duration within}) recapTrack(
  PlaybackSession session,
  Duration position,
) {
  final tracks = session.audioTracks;
  if (tracks == null || tracks.isEmpty) throw AiException(l10n.recapFailed);
  final (index, within) = session.getIndexAndOffset(position);
  return (url: tracks[index].contentUrl, within: within);
}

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

  Future<Uint8List> fetch(
    String itemId,
    Duration position, {
    CancelToken? cancel,
  }) async {
    void stopIfCancelled() {
      if (cancel?.isCancelled ?? false) throw const AiCancelled();
    }

    stopIfCancelled();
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
      stopIfCancelled();
      final track = recapTrack(session, position);
      final url = track.url;
      final folder = url.substring(0, url.lastIndexOf('/'));
      final playlist = await _get<String>(
        url,
        responseType: .plain,
        cancel: cancel,
      );
      final audio = BytesBuilder(copy: false);
      for (final name in segmentsBefore(playlist, position: track.within)) {
        stopIfCancelled();
        audio.add(await _segment('$folder/$name', cancel: cancel));
      }
      return audio.takeBytes();
    } finally {
      // Closed without a sync, so the place in the book stays as it is.
      try {
        await _client.request<Object?>(
          ApiRoutes.sessionClose(session.id),
          method: .post,
        );
      } catch (_) {
        // The place in the book stays as it is either way.
      }
    }
  }

  /// A piece is made when it is first asked for, so it may take a moment.
  Future<Uint8List> _segment(String path, {CancelToken? cancel}) async {
    for (var attempt = 0; ; attempt++) {
      if (cancel?.isCancelled ?? false) throw const AiCancelled();
      try {
        return await _get<Uint8List>(
          path,
          responseType: .bytes,
          cancel: cancel,
        );
      } on ApiException catch (e) {
        // Audiobookshelf answers 404 until the piece is written.
        if (e.statusCode != 404 || attempt == 20) rethrow;
        await _waitOrCancel(cancel);
      }
    }
  }

  Future<T> _get<T>(
    String path, {
    required ResponseType responseType,
    CancelToken? cancel,
  }) async {
    if (cancel?.isCancelled ?? false) throw const AiCancelled();
    try {
      final response = await _client.request<T>(
        path,
        method: .get,
        responseType: responseType,
        extra: _noCache,
        requestCancelToken: cancel,
      );
      return response.data as T;
    } on ApiException {
      if (cancel?.isCancelled ?? false) throw const AiCancelled();
      rethrow;
    }
  }

  Future<void> _waitOrCancel(CancelToken? cancel) async {
    const pause = Duration(milliseconds: 500);
    if (cancel == null) {
      await Future<void>.delayed(pause);
      return;
    }
    await Future.any<void>([
      Future<void>.delayed(pause),
      cancel.whenCancel.then<void>((_) {}),
    ]);
  }
}
