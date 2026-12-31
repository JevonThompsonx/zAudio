import 'dart:typed_data';

import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_secure_storage/flutter_secure_storage.dart';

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

final serviceProvider = FutureProvider.family<Service?, ServiceKind>(
  (ref, kind) => const ServiceStore().read(kind),
);

Options _options(Map<String, Object> headers) => Options(
  headers: headers,
  followRedirects: false,
  sendTimeout: const Duration(seconds: 95),
  // Just under the 100 seconds after which Cloudflare gives up.
  receiveTimeout: const Duration(seconds: 95),
);

/// The home AI server of the z apps.
class AiServer {
  new(this.service, {Dio? dio}) : _dio = dio ?? Dio();

  final Service service;
  final Dio _dio;

  /// The words in a piece of audio.
  Future<String> transcribe(Uint8List audio) async {
    final response = await _dio.postUri<Map<String, dynamic>>(
      service.uri('transcribe'),
      data: Stream.value(audio),
      options: _options({
        'X-Auth-Secret': service.key,
        'Content-Type': 'application/octet-stream',
        'Content-Length': audio.length,
      }),
    );
    return response.data?['text'] as String? ?? '';
  }

  /// Never sends the header that allows a paid model.
  Future<String> chat(String system, String user) async {
    final response = await _dio.postUri<Map<String, dynamic>>(
      service.uri('chat'),
      data: {
        'messages': [
          {'role': 'system', 'content': system},
          {'role': 'user', 'content': user},
        ],
      },
      options: _options({'X-Auth-Secret': service.key}),
    );
    return response.data?['content'] as String? ?? '';
  }
}

class FoundBook {
  const new(this.key, this.title, this.by);

  final String key;
  final String title;
  final String by;
}

/// zMedia finds and fetches books for the library.
class ZMedia {
  new(this.service, {Dio? dio}) : _dio = dio ?? Dio();

  final Service service;
  final Dio _dio;

  Options get _auth => _options({'Authorization': 'Bearer ${service.key}'});

  Future<List<FoundBook>> searchBooks(String query) async {
    final response = await _dio.getUri<Map<String, dynamic>>(
      service
          .uri('v1/search')
          .replace(queryParameters: {'q': query, 'kind': 'book'}),
      options: _auth,
    );
    final results = response.data?['results'] as List? ?? const [];
    return [
      for (final r in results.cast<Map<String, dynamic>>())
        FoundBook(
          r['key'] as String,
          r['title'] as String,
          r['by'] as String? ?? '',
        ),
    ];
  }

  Future<void> request(String key) async {
    await _dio.postUri<Object?>(
      service.uri('v1/requests'),
      data: {'key': key},
      options: _auth,
    );
  }
}
