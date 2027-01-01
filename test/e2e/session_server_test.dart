// Checks on a throwaway server that a stream which the server forgot keeps its
// place and its time. The server is restarted in the middle:
//   ABS_URL=http://127.0.0.1:13399 ABS_CONTAINER=name flutter test test/e2e/session_server_test.dart
// It needs a root user with the password "throwaway" and a book of two minutes.
import 'dart:io';

import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:zaudio/api/abs/abs_api.dart';
import 'package:zaudio/app/repositories/session_repository.dart';
import 'package:zaudio/features/player/logic/sessions_cleanup.dart';

import '../fakes/fake_stores.dart';
import '../helpers/init_globals.dart';

void main() {
  final url = Platform.environment['ABS_URL'];
  final container = Platform.environment['ABS_CONTAINER'];

  test(
    'a stream the server forgot',
    () async {
      await initGlobals();
      addTearDown(disposeGlobals);
      final dio = Dio(BaseOptions(baseUrl: url!));
      final login = await dio.post<Map<String, dynamic>>(
        '/login',
        data: {'username': 'root', 'password': 'throwaway'},
        options: Options(headers: {'x-return-tokens': 'true'}),
      );
      final user = login.data!['user'] as Map<String, dynamic>;
      final token = (user['accessToken'] ?? user['token']) as String;
      dio.options.headers['Authorization'] = 'Bearer $token';
      final client = ApiClient(
        baseUrl: Uri.parse(url),
        getAccessToken: () async => token,
      );
      final libraries = await LibraryApi(client).getAll();
      final book = LibraryItemsResponse.fromJson(
        await LibraryApi(client).getItemsRaw(
          libraries.first.id,
          const LibraryItemsRequestParams(minified: true),
        ),
      ).results.first;

      final repo = SessionRepository(ItemApi(client), SessionsApi(client));
      final session = await repo.createSession(
        itemId: book.id,
        params: const PlayItemRequestParams(
          mediaPlayer: 'test',
          supportedMimeTypes: ['audio/mpeg'],
        ),
      );
      await repo.syncSession(
        sessionId: session.id,
        params: const SyncSessionRequestParams(
          currentTime: Duration(seconds: 20),
          timeListened: Duration(seconds: 20),
        ),
      );

      expect(
        (await Process.run('docker', ['restart', container!])).exitCode,
        0,
      );
      for (var i = 0; i < 60; i++) {
        try {
          await dio.get<Object?>('/ping');
          break;
        } on DioException {
          await Future<void>.delayed(const Duration(milliseconds: 500));
        }
      }

      final store = FakeSessionStore();
      await store.save(
        session.copyWith(
          currentTime: const Duration(seconds: 50),
          timeListening: const Duration(seconds: 30),
          updatedAt: DateTime.now(),
        ),
      );
      await SessionsCleanup(
        userId: session.userId,
        repo: repo,
        store: store,
        progressStore: FakeProgressStore(userId: session.userId),
      ).cleanup();

      expect(store.sessions, isEmpty);
      final progress = await dio.get<Map<String, dynamic>>(
        '/api/me/progress/${book.id}',
      );
      expect(progress.data!['currentTime'], 50);
      final heard = await dio.get<Map<String, dynamic>>(
        '/api/me/listening-sessions',
      );
      final times = [
        for (final s in heard.data!['sessions'] as List)
          (s as Map<String, dynamic>)['timeListening'],
      ];
      expect(times.fold<num>(0, (sum, t) => sum + (t as num)), 50);
    },
    skip: url == null || container == null ? 'needs a throwaway server' : false,
  );
}
