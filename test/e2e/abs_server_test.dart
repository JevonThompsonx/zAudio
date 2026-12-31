// Checks the library calls against a real, empty, throwaway server:
//   ABS_URL=http://127.0.0.1:13399 ABS_AUDIO=/path/a.mp3 flutter test test/e2e
// It creates the root user and a library in /audiobooks. Never point it at a
// server that holds anything.
import 'dart:io';

import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:zaudio/api/abs/abs_api.dart';
import 'package:zaudio/api/abs/client/api_client.dart';
import 'package:zaudio/features/ai/logic/book_info.dart';

void main() {
  final url = Platform.environment['ABS_URL'];
  final audio = Platform.environment['ABS_AUDIO'];

  test(
    'upload, list, rename and remove a book',
    () async {
      final dio = Dio(BaseOptions(baseUrl: url!));
      await dio.post<Object?>(
        '/init',
        data: {
          'newRoot': {'username': 'root', 'password': 'throwaway'},
        },
      );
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
      final library =
          (await dio.post<Map<String, dynamic>>(
            '/api/libraries',
            data: {
              'name': 'Books',
              'mediaType': 'book',
              'folders': [
                {'fullPath': '/audiobooks'},
              ],
            },
            options: Options(headers: {'Authorization': 'Bearer $token'}),
          )).data!;
      final libraryId = library['id'] as String;
      final folderId =
          ((library['folders'] as List).first as Map)['id'] as String;

      final libraries = LibraryApi(client);
      await libraries.upload(
        libraryId: libraryId,
        folderId: folderId,
        title: 'The_Test_Road',
        author: 'Ann Author',
        series: 'Roads',
        files: [FileUpload.fromPath(filename: '01.mp3', filePath: audio!)],
      );
      await libraries.scan(libraryId);

      Future<List<LibraryItem>> list() async => LibraryItemsResponse.fromJson(
        await libraries.getItemsRaw(
          libraryId,
          const LibraryItemsRequestParams(minified: true),
        ),
      ).results;

      var items = await list();
      for (var i = 0; i < 40 && items.isEmpty; i++) {
        await Future<void>.delayed(const Duration(milliseconds: 500));
        items = await list();
      }
      final book = BookInfo.of(items.single, null)!;
      expect(book.author, 'Ann Author');
      expect(book.series, 'Roads');
      expect(book.duration.inSeconds, inInclusiveRange(19, 21));

      final renamed = await ItemApi(client).updateMedia(
        libraryItemId: book.id,
        parameters: const UpdateItemMediaReqParams.book(
          metadata: UpdateMediaMetadataReqParams.book(title: 'The Test Road'),
        ),
      );
      expect(renamed.media.metadata.title, 'The Test Road');

      await ItemApi(client).delete(book.id, deleteFiles: true);
      expect(await list(), isEmpty);
      expect(
        Directory(
          Platform.environment['ABS_FILES']!,
        ).listSync(recursive: true).whereType<File>(),
        isEmpty,
      );
    },
    skip: url == null ? 'needs a throwaway server' : false,
  );
}
