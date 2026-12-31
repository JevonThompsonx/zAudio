// Cuts real audio out of a book on a throwaway server (it deletes nothing):
//   ABS_URL=http://127.0.0.1:13399 ABS_RECAP_OUT=/some/dir flutter test test/e2e/recap_server_test.dart
// The server needs a root user with the password "throwaway" and a book of at
// least one minute.
import 'dart:io';

import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:zaudio/api/abs/abs_api.dart';
import 'package:zaudio/features/ai/logic/recap.dart';

void main() {
  final url = Platform.environment['ABS_URL'];
  final out = Platform.environment['ABS_RECAP_OUT'];

  test('the audio before a place is cut out', () async {
    final dio = Dio(BaseOptions(baseUrl: url!));
    final login = await dio.post<Map<String, dynamic>>(
      '/login',
      data: {'username': 'root', 'password': 'throwaway'},
      options: Options(headers: {'x-return-tokens': 'true'}),
    );
    final user = login.data!['user'] as Map<String, dynamic>;
    final token = (user['accessToken'] ?? user['token']) as String;
    final client = ApiClient(
      baseUrl: Uri.parse(url),
      getAccessToken: () async => token,
    );
    final libraries = await LibraryApi(client).getAll();
    final items = LibraryItemsResponse.fromJson(
      await LibraryApi(client).getItemsRaw(
        libraries.first.id,
        const LibraryItemsRequestParams(minified: true),
      ),
    ).results;
    final book = items.firstWhere(
      (i) => (i.media as BookMedia).duration! > const Duration(minutes: 1),
    );

    final heard = await RecapAudio(client)
        .fetch(book.id, const Duration(seconds: 40));

    // MPEG transport stream packets start with this byte.
    expect(heard.first, 0x47);
    File('$out/heard.ts').writeAsBytesSync(heard);
  }, skip: url == null || out == null ? 'needs a throwaway server' : false);
}
