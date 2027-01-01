import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:zaudio/api/abs/abs_api.dart';
import 'package:zaudio/app/models/user.dart';
import 'package:zaudio/app/providers/authenticated_user_provider.dart';
import 'package:zaudio/app/providers/connection_providers.dart';
import 'package:zaudio/app/providers/media_progress_map_provider.dart';
import 'package:zaudio/app/providers/repository_providers.dart';
import 'package:zaudio/app/providers/settings_provider.dart';
import 'package:zaudio/app/repositories/session_repository.dart';
import 'package:zaudio/features/player/logic/play_request_params.dart';
import 'package:zaudio/features/player/logic/playback_sync_service.dart';
import 'package:zaudio/features/player/logic/session_notifier.dart';
import 'package:zaudio/features/player/logic/sessions_cleanup.dart';
import 'package:zaudio/shared/helpers/app_error.dart';
import 'package:zaudio/storage/local/progress_store.dart';
import 'package:zaudio/storage/local/session_store.dart';

import '../../../fakes/fake_api.dart';
import '../../../fakes/fake_playback_history_notifier.dart';
import '../../../fakes/fake_session.dart';
import '../../../fakes/fake_stores.dart';
import '../../../helpers/init_globals.dart';

class _Api extends FakeSessionsApi {
  ApiExceptionType? localError;

  /// Set to hold answers back; each call takes the next one.
  List<Completer<void>> gates = [];

  Future<void> _pass() async {
    if (gates.isNotEmpty) await gates.removeAt(0).future;
  }

  @override
  Future<void> syncLocal({required PlaybackSession localSession}) async {
    await _pass();
    if (localError case final type?) throw ApiException('no', type: type);
    return super.syncLocal(localSession: localSession);
  }

  @override
  Future<void> syncSession({
    required String sessionId,
    required SyncSessionRequestParams params,
  }) async {
    await _pass();
    return super.syncSession(sessionId: sessionId, params: params);
  }

  @override
  Future<void> closeSession({
    required String sessionId,
    SyncSessionRequestParams? params,
  }) async {
    if (syncErrorType case final type?) throw ApiException('no', type: type);
  }
}

void main() {
  late FakeSessionStore store;
  late FakeProgressStore progress;
  late _Api api;
  late ProviderContainer container;

  const s10 = Duration(seconds: 10);
  const s20 = Duration(seconds: 20);
  const s40 = Duration(seconds: 40);

  final user = UserDomain(
    id: 'user-id',
    username: 'test-user',
    userType: 'root',
    serverUrl: Uri.parse('http://localhost'),
  );

  setUpAll(() async => initGlobals());
  tearDownAll(disposeGlobals);

  setUp(() {
    store = FakeSessionStore();
    progress = FakeProgressStore(userId: user.id);
    api = _Api();
    container = ProviderContainer(
      overrides: [
        sessionStoreProvider.overrideWithValue(store),
        progressStoreProvider(user.id).overrideWithValue(progress),
        currentUserProvider.overrideWithValue(user),
        authenticatedUserProvider.overrideWith((ref) async => user),
        isServerOfflineProvider.overrideWithValue(false),
        sessionRepositoryProvider.overrideWith(
          (ref, _) => SessionRepository(FakeItemApi(), api),
        ),
        playRequestParamsProvider.overrideWith(
          (ref) async => const PlayItemRequestParams(),
        ),
        mediaProgressMapProvider.overrideWith((ref) async => {}),
      ],
    );
    addTearDown(container.dispose);
  });

  SessionNotifier notifier() => container.read(sessionProvider.notifier);

  Future<void> cleanup(PlaybackSession session) async {
    store.sessions[session.id] = session;
    await container.read(sessionsCleanupProvider(user)).cleanup();
  }

  PlaybackSession heard(PlaybackSession base) => base.copyWith(
    currentTime: const Duration(minutes: 30),
    timeListening: const Duration(minutes: 10),
  );

  group('a saved session', () {
    test('stays when the server has trouble', () async {
      api.localError = .server;
      await cleanup(heard(fakeLocalBookSession));
      expect(store.sessions, hasLength(1));
    });

    test('goes when the server refused it for a month', () async {
      api.localError = .server;
      await cleanup(
        heard(fakeLocalBookSession).copyWith(
          updatedAt: DateTime.now().subtract(const Duration(days: 31)),
        ),
      );
      expect(store.sessions, isEmpty);
    });

    test('goes when the server does not know the book', () async {
      api.localError = .notFound;
      await cleanup(heard(fakeLocalBookSession));
      expect(store.sessions, isEmpty);
    });

    test('of a stream the server forgot is sent as an offline one', () async {
      api.syncErrorType = .notFound;
      await cleanup(heard(fakeBookSession));

      final sent = api.localSyncCalls.single;
      expect(sent.playMethod, PlayMethod.local);
      // The old id may still be in the history of the server.
      expect(sent.id, isNot(fakeBookSession.id));
      expect(sent.currentTime, const Duration(minutes: 30));
      expect(sent.timeListening, const Duration(minutes: 10));
      expect(store.sessions, isEmpty);
    });

    test('of a forgotten stream stays when that fails too', () async {
      api
        ..syncErrorType = .notFound
        ..localError = .network;
      await cleanup(heard(fakeBookSession));
      expect(store.sessions.keys, [fakeBookSession.id]);
    });
  });

  test('a session saved again during the cleanup stays', () async {
    final gate = Completer<void>();
    api.gates = [gate];
    final old = heard(fakeLocalBookSession);
    final running = cleanup(old);
    await pumpEventQueue();
    final newer = old.copyWith(
      timeListening: const Duration(minutes: 11),
      updatedAt: DateTime.now().add(const Duration(seconds: 1)),
    );
    store.sessions[old.id] = newer;
    gate.complete();
    await running;

    expect(store.sessions[old.id], newer);
  });

  group('a stream', () {
    test('keeps its place when the server forgot the session', () async {
      notifier().state = fakeBookSession;
      api.syncErrorType = .notFound;
      await expectLater(notifier().sync(s20, s20), throwsA(isA<AppError>()));
      expect(store.sessions[fakeBookSession.id]?.currentTime, s20);
    });

    test('does not save time again that was sent', () async {
      notifier().state = fakeBookSession;
      await notifier().sync(s20, s20);
      api.syncErrorType = .network;
      await expectLater(notifier().sync(s20, s40), throwsA(isA<AppError>()));

      expect(store.sessions[fakeBookSession.id]?.timeListening, Duration.zero);
    });

    test('saves the time that was not sent when it is closed', () async {
      notifier().state = fakeBookSession;
      await notifier().sync(s20, s20);
      api.syncErrorType = .network;
      await expectLater(
        notifier().sync(s10, const Duration(seconds: 30), closing: true),
        throwsA(isA<AppError>()),
      );
      await notifier().close();

      final saved = store.sessions[fakeBookSession.id];
      expect(saved?.timeListening, s10);
      expect(saved?.currentTime, const Duration(seconds: 30));
    });
  });

  group('two syncs at once', () {
    test('count both times', () async {
      notifier().state = fakeLocalBookSession;
      final gates = [Completer<void>(), Completer<void>()];
      api.gates = [...gates];
      final first = notifier().sync(s20, s20);
      final second = notifier().sync(s20, s40);
      await pumpEventQueue();
      gates[1].complete();
      await second;
      gates[0].complete();
      await first;

      final now = container.read(sessionProvider);
      expect(now?.timeListening, s40);
      expect(now?.currentTime, s40);
    });

    test('keep the newer one that failed', () async {
      notifier().state = fakeLocalBookSession;
      final gates = [Completer<void>(), Completer<void>()];
      api.gates = [...gates];
      final first = notifier().sync(s20, s20);
      final second = notifier().sync(s20, s40);
      await pumpEventQueue();
      gates[1].completeError(const ApiException('no', type: .network));
      await second;
      gates[0].complete();
      await first;

      final saved = store.sessions[fakeLocalBookSession.id];
      expect(saved?.timeListening, s40);
      expect(saved?.currentTime, s40);
    });

    test('a late answer does not open a closed session', () async {
      notifier().state = fakeLocalBookSession;
      final gate = Completer<void>();
      api.gates = [gate];
      final late = notifier().sync(s20, s20);
      await pumpEventQueue();
      await notifier().close();
      gate.complete();
      await late;

      expect(container.read(sessionProvider), isNull);
    });
  });

  test('the session of another user is not continued', () async {
    final other = heard(fakeLocalBookSession).copyWith(userId: 'someone-else');
    store.sessions[other.id] = other;

    final session = await notifier().createLocal(
      item: LibraryItem(
        id: 'item-1',
        libraryId: 'library-id',
        mediaType: .book,
        media: const .book(id: 'm', metadata: .book()),
        addedAt: .now(),
        updatedAt: .now(),
        isMissing: false,
      ),
      isSameUser: false,
    );

    expect(session.userId, user.id);
    expect(session.currentTime, Duration.zero);
    expect(store.sessions[other.id], other);
  });

  test('an error while playing closes the session', () async {
    final closings = <bool>[];
    final service = PlaybackSyncService(
      session: fakeBookSession,
      history: FakePlaybackHistoryNotifier(),
      getSyncInterval: () => const Duration(hours: 1),
      getPosition: () => s20,
      isPlaying: () => true,
      onSync: (_, _, {closing = false}) async => closings.add(closing),
      onClose: () async {},
      onMarkComplete: () async {},
    );
    await service.onPlay();
    await Future<void>.delayed(const Duration(milliseconds: 250));
    await service.onError();
    await service.dispose();
    expect(closings, [false, true]);
  });
}
