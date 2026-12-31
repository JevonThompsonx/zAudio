import 'dart:typed_data';

import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_secure_storage/flutter_secure_storage.dart';
import 'package:zaudio/app/init.dart';
import 'package:zaudio/features/ai/logic/tiers.dart';

/// A server of the owner's: where it is and the key for it.
class Service {
  const new(this.url, this.key);

  final String url;
  final String key;

  Uri uri(String path) =>
      Uri.parse('${url.trim().replaceFirst(RegExp(r'/+$'), '')}/$path');

  /// A bare host name means https.
  static String address(String typed) {
    final url = typed.trim();
    return url.isEmpty || url.contains('://') ? url : 'https://$url';
  }
}

enum ServiceKind { ai, zmedia }

class ServiceStore {
  const new([this._storage = const FlutterSecureStorage()]);

  final FlutterSecureStorage _storage;

  Future<Service?> read(ServiceKind kind) async {
    final url = await _storage.read(key: 'service:${kind.name}:url');
    final key = await _storage.read(key: 'service:${kind.name}:key');
    if (url == null || url.isEmpty || key == null || key.isEmpty) return null;
    return Service(url, key);
  }

  /// An empty address or key forgets the server.
  Future<void> write(ServiceKind kind, String url, String key) async {
    final keep = url.trim().isNotEmpty && key.trim().isNotEmpty;
    await _storage.write(
      key: 'service:${kind.name}:url',
      value: keep ? Service.address(url) : null,
    );
    await _storage.write(
      key: 'service:${kind.name}:key',
      value: keep ? key.trim() : null,
    );
  }
}

final serviceStoreProvider = Provider((ref) => const ServiceStore());

final serviceProvider = FutureProvider.family<Service?, ServiceKind>(
  (ref, kind) => ref.watch(serviceStoreProvider).read(kind),
);

Options _options(Map<String, Object> headers) => Options(
  headers: headers,
  // The key must not follow a redirect to another host.
  followRedirects: false,
  sendTimeout: const Duration(seconds: 95),
  // Just under the 100 seconds after which Cloudflare gives up.
  receiveTimeout: const Duration(seconds: 95),
);

Dio _newDio() => Dio(BaseOptions(connectTimeout: const Duration(seconds: 8)));

/// Runs one request and says in words for a person what went wrong.
Future<Map<String, dynamic>> _ask(
  Future<Response<Object?>> Function() send,
) async {
  final Response<Object?> response;
  try {
    response = await send();
  } on DioException catch (e) {
    if (e.type == .cancel) throw const AiCancelled();
    final code = e.response?.statusCode;
    final body = e.response?.data;
    // The AI server explains itself in "detail", zMedia in "error.message".
    final said = switch (body) {
      {'detail': final String text} => text,
      {'error': {'message': final String text}} => text,
      _ => '',
    };
    throw AiException(
      code == 401 || code == 403
          ? l10n.serverKeyRefused
          : said.isNotEmpty
          ? said
          : code != null
          ? l10n.serverAnswered(code)
          : e.type == .receiveTimeout || e.type == .sendTimeout
          ? l10n.serverTooSlow
          : l10n.serverUnreachable,
    );
  }
  final data = response.data;
  if (data is Map<String, dynamic>) return data;
  throw AiException(l10n.serverUnknownAnswer);
}

/// The home AI server of the z apps.
class AiServer {
  new(this.service, {Dio? dio}) : _dio = dio ?? _newDio();

  final Service service;
  final Dio _dio;

  /// The name of the text model, or null when the server has none ready.
  Future<String?> textModel() async {
    final answer = await _ask(
      () => _dio.getUri<Object?>(
        service.uri('models'),
        options: _options({'X-Auth-Secret': service.key}),
      ),
    );
    return switch (answer['text']) {
      {'model': final String model, 'ready': true} => model,
      {'ready': _} => null,
      _ => throw AiException(l10n.serverUnknownAnswer),
    };
  }

  /// Loads the speech model, so that the next recording is written down
  /// sooner. It only saves time, so a failure is not told.
  Future<void> warm({CancelToken? cancel}) async {
    try {
      await _dio.postUri<Object?>(
        service.uri('warm'),
        options: _options({'X-Auth-Secret': service.key}),
        cancelToken: cancel,
      );
    } on DioException {
      return;
    }
  }

  /// The words in a piece of audio.
  Future<String> transcribe(Uint8List audio, {CancelToken? cancel}) async {
    final answer = await _ask(
      () => _dio.postUri<Object?>(
        service.uri('transcribe'),
        data: Stream.value(audio),
        cancelToken: cancel,
        options: _options({
          'X-Auth-Secret': service.key,
          'Content-Type': 'application/octet-stream',
          'Content-Length': audio.length,
        }),
      ),
    );
    return answer['text'] as String? ?? '';
  }

  /// Never sends the header that allows a paid model.
  Future<String> chat(String system, String user, {CancelToken? cancel}) async {
    final answer = await _ask(
      () => _dio.postUri<Object?>(
        service.uri('chat'),
        data: {
          'messages': [
            {'role': 'system', 'content': system},
            {'role': 'user', 'content': user},
          ],
        },
        cancelToken: cancel,
        options: _options({'X-Auth-Secret': service.key}),
      ),
    );
    return answer['content'] as String? ?? '';
  }
}

class FoundBook {
  const new(this.key, this.title, this.by, {this.have = false});

  final String key;
  final String title;
  final String by;

  /// Already in the library, as far as zMedia knows.
  final bool have;
}

/// A book that was asked for, and how far it is.
class AskedBook {
  const new(this.title, this.state, this.message);

  final String title;
  final String state;
  final String message;
}

/// zMedia finds and fetches books for the library.
class ZMedia {
  new(this.service, {Dio? dio}) : _dio = dio ?? _newDio();

  final Service service;
  final Dio _dio;

  Options get _auth => _options({'Authorization': 'Bearer ${service.key}'});

  Future<Map<String, dynamic>> _get(
    String path, [
    Map<String, String>? query,
  ]) => _ask(
    () => _dio.getUri<Object?>(
      service.uri(path).replace(queryParameters: query),
      options: _auth,
    ),
  );

  /// Throws when the address or key is wrong, or when it is not zMedia.
  Future<void> check() async {
    final status = await _get('v1/status');
    if (status['api'] != 1) throw AiException(l10n.serverUnknownAnswer);
  }

  Future<List<FoundBook>> searchBooks(String query) async {
    final answer = await _get('v1/search', {'q': query, 'kind': 'book'});
    return [
      for (final r in _maps(answer['results']))
        if (r case {'key': final String key, 'title': final String title})
          FoundBook(
            key,
            title,
            r['by'] as String? ?? '',
            // Says null when it is not in the library.
            have: r['have'] is Map,
          ),
    ];
  }

  Future<void> request(String key) => _ask(
    () => _dio.postUri<Object?>(
      service.uri('v1/requests'),
      data: {'key': key},
      options: _auth,
    ),
  );

  /// The books that were asked for before.
  Future<List<AskedBook>> asked() async {
    final answer = await _get('v1/requests');
    return [
      for (final r in _maps(answer['requests']))
        if (r['kind'] == 'book' && r['state'] != 'cancelled')
          AskedBook(
            r['title'] as String? ?? '',
            r['state'] as String? ?? '',
            r['message'] as String? ?? '',
          ),
    ];
  }

  static Iterable<Map<String, dynamic>> _maps(Object? list) =>
      list is List ? list.whereType<Map<String, dynamic>>() : const [];
}
