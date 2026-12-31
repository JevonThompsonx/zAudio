import 'dart:async';
import 'dart:typed_data';

import 'package:dio/dio.dart';
import 'package:zaudio/api/abs/abs_api.dart';

/// A throwaway Audiobookshelf that answers the recap's HLS requests.
class FakeRecapServer extends Interceptor {
  new({this.segmentStatus = 200, this.closeStatus = 200, this.cancelAfter});

  final int segmentStatus;
  final int closeStatus;

  /// Cancels the request token after this delay, on a piece request.
  final Duration? cancelAfter;

  var playlistRequests = 0;
  var segmentRequests = 0;
  var closeRequests = 0;

  final session = PlaybackSession(
    id: 'session-1',
    userId: 'user-1',
    libraryId: 'library-1',
    libraryItemId: 'item-1',
    mediaType: .book,
    duration: const Duration(minutes: 6),
    startedAt: DateTime(2026),
    updatedAt: DateTime(2026),
    audioTracks: const [
      AudioTrack(
        index: 0,
        startOffset: Duration.zero,
        duration: Duration(minutes: 6),
        title: 'Track 1',
        contentUrl: 'https://abs.example/recap/playlist.m3u8',
      ),
    ],
  );

  @override
  void onRequest(RequestOptions options, RequestInterceptorHandler handler) {
    final path = options.uri.path;
    if (options.method == 'POST' && path.endsWith('/play')) {
      handler.resolve(
        Response(
          requestOptions: options,
          statusCode: 200,
          data: session.toJson(),
        ),
      );
      return;
    }
    if (options.method == 'GET' && path.endsWith('playlist.m3u8')) {
      playlistRequests++;
      handler.resolve(
        Response(
          requestOptions: options,
          statusCode: 200,
          data:
              '#EXTM3U\n'
              '#EXTINF:6,\n'
              'out-0.ts\n'
              '#EXT-X-ENDLIST\n',
        ),
      );
      return;
    }
    if (options.method == 'GET' && path.endsWith('.ts')) {
      segmentRequests++;
      final cancelAfter = this.cancelAfter;
      if (cancelAfter != null) {
        Timer(cancelAfter, () => options.cancelToken?.cancel());
      }
      if (segmentStatus == 200) {
        handler.resolve(
          Response(
            requestOptions: options,
            statusCode: 200,
            data: Uint8List.fromList([0x47, 1, 2]),
          ),
        );
      } else {
        handler.reject(
          DioException(
            requestOptions: options,
            type: DioExceptionType.badResponse,
            response: Response(
              requestOptions: options,
              statusCode: segmentStatus,
            ),
          ),
          true,
        );
      }
      return;
    }
    if (options.method == 'POST' && path.endsWith('/close')) {
      closeRequests++;
      if (closeStatus == 200) {
        handler.resolve(Response(requestOptions: options, statusCode: 200));
      } else {
        handler.reject(
          DioException(
            requestOptions: options,
            type: DioExceptionType.badResponse,
            response: Response(
              requestOptions: options,
              statusCode: closeStatus,
            ),
          ),
          true,
        );
      }
      return;
    }
    handler.next(options);
  }
}
