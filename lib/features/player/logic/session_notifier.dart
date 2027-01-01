import 'dart:async';
import 'dart:developer';

import 'package:riverpod_annotation/riverpod_annotation.dart';
import 'package:zaudio/api/abs/abs_api.dart';
import 'package:zaudio/app/init.dart';
import 'package:zaudio/app/logs/log_service.dart';
import 'package:zaudio/app/providers/authenticated_user_provider.dart';
import 'package:zaudio/app/providers/connection_providers.dart';
import 'package:zaudio/app/providers/media_progress_map_provider.dart';
import 'package:zaudio/app/providers/repository_providers.dart';
import 'package:zaudio/app/providers/settings_provider.dart';
import 'package:zaudio/features/player/logic/play_request_params.dart';
import 'package:zaudio/features/player/logic/session_extensions.dart';
import 'package:zaudio/shared/helpers/app_error.dart';
import 'package:zaudio/shared/helpers/extensions.dart';
import 'package:zaudio/storage/local/session_store.dart';

part 'session_notifier.g.dart';

@Riverpod(keepAlive: true)
class SessionNotifier extends _$SessionNotifier {
  @override
  PlaybackSession? build() => null;

  bool get isLocal => state?.playMethod == .local;

  /// What was written to the phone last, which an older sync must not remove.
  PlaybackSession? _saved;

  Future<void> _save(PlaybackSession session) {
    _saved = session;
    return ref.read(sessionStoreProvider).save(session);
  }

  /// The server has [synced]. Syncs overlap on a slow network, so a later one
  /// may have saved more, and the session may be closed by now.
  Future<void> _wasSynced(PlaybackSession synced) async {
    final now = state;
    if (now != null &&
        now.id == synced.id &&
        !now.updatedAt.isAfter(synced.updatedAt)) {
      state = synced;
    }
    final saved = _saved;
    if (saved != null &&
        saved.id == synced.id &&
        saved.updatedAt.isAfter(synced.updatedAt)) {
      return;
    }
    await ref.read(sessionStoreProvider).delete(synced.id);
  }

  Future<PlaybackSession> create({
    required String itemId,
    String? episodeId,
  }) async {
    final user = await ref.read(authenticatedUserProvider.future);
    final repo = ref.read(sessionRepositoryProvider(user));
    final params = await ref.read(playRequestParamsProvider.future);

    final session = await repo.createSession(
      itemId: itemId,
      params: params,
      episodeId: episodeId,
    );

    await ref.read(sessionStoreProvider).save(session);

    state = session;
    LogService.log(
      'session created for ${session.displayTitle}',
      source: 'SessionNotifier',
    );
    return session;
  }

  Future<PlaybackSession> createLocal({
    required LibraryItem item,
    String? episodeId,
    required bool isSameUser,
  }) async {
    final userId = ref.read(currentUserProvider)?.id ?? 'user-id';
    final existing = ref
        .read(sessionStoreProvider)
        .getAll()
        .firstWhereOrNull(
          (s) =>
              s.playMethod == .local &&
              s.userId == userId &&
              s.libraryItemId == item.id &&
              s.episodeId == episodeId,
        );
    if (existing != null) {
      state = existing;
      LogService.log(
        'local session resumed for ${existing.displayTitle}',
        source: 'SessionNotifier',
      );
      return existing;
    }

    Duration currentOffset = Duration.zero;
    final mediaProgress = await ref.read(
      mediaProgressFromMapProvider(item.id, episodeId).future,
    );
    final progress = _latestProgress(mediaProgress, item.userMediaProgress);
    if (progress?.currentTime != null) {
      currentOffset = progress!.currentTime!;
    }
    final params = await ref.read(playRequestParamsProvider.future);
    var session = item.toPlaybackSession(
      userId,
      deviceInfo: params.deviceInfo,
      episodeId: episodeId,
      currentOffset: currentOffset,
    );
    if (!isSameUser) {
      session = session.copyWith(
        currentTime: Duration.zero,
        timeListening: Duration.zero,
      );
    }

    await ref.read(sessionStoreProvider).save(session);
    state = session;
    LogService.log(
      'local session created for ${session.displayTitle}',
      source: 'SessionNotifier',
    );
    return session;
  }

  Future<void> sync(
    Duration totalListened,
    Duration position, {
    bool closing = false,
  }) async {
    final session = state;
    if (session == null) {
      // log('no session to sync');
      return;
    }

    final updated = session.copyWith(
      currentTime: position,
      timeListening: (session.timeListening ?? .zero) + totalListened,
      updatedAt: DateTime.now(),
    );

    if (isLocal) {
      // Before anything is awaited, so that the next sync adds to this one.
      if (!closing) {
        state = updated;
      }
      await _save(updated);

      if (ref.read(isServerOfflineProvider)) return;

      try {
        final user = await ref.read(authenticatedUserProvider.future);
        final repo = ref.read(sessionRepositoryProvider(user));
        await repo.syncLocal(localSession: updated.stripped);
      } catch (e) {
        LogService.log(
          'Local session saved locally, server sync deferred',
          source: 'SessionNotifier',
          originalError: e,
          level: .error,
        );
        return;
      }
    } else {
      if (ref.read(isServerOfflineProvider)) {
        await _savePosition(session, totalListened, position, closing: closing);
        throw AppError(
          'No Server Connection',
          localizedMessage: l10n.errorNetwork,
          stackTrace: StackTrace.current,
          type: .network,
        );
      }

      final user = await ref.read(authenticatedUserProvider.future);
      final repo = ref.read(sessionRepositoryProvider(user));
      try {
        await repo.syncSession(
          sessionId: session.id,
          params: SyncSessionRequestParams(
            currentTime: position,
            timeListened: totalListened,
          ),
        );
      } on AppError {
        await _savePosition(session, totalListened, position, closing: closing);
        rethrow;
      }
    }

    await _wasSynced(updated);

    log(
      '${position.toTime()}: sync success '
      'listened: ${totalListened.toReadableDuration(showSeconds: true)}',
    );
  }

  /// Keeps a stream's place for the cleanup to send. That also sends the saved
  /// listening time, so only time the server does not have is saved: none while
  /// playing, because the next sync sends it, and all of it when closing.
  Future<void> _savePosition(
    PlaybackSession session,
    Duration unsent,
    Duration position, {
    required bool closing,
  }) async {
    final withPosition = session.copyWith(
      currentTime: position,
      updatedAt: DateTime.now(),
    );
    if (!closing && state?.id == session.id) {
      state = withPosition;
    }
    await _save(withPosition.copyWith(timeListening: closing ? unsent : .zero));
  }

  Future<void> close() async {
    final session = state;
    if (session == null) {
      // log('no session to close');
      return;
    }

    try {
      if (!isLocal && ref.read(currentUserProvider) != null) {
        final user = await ref.read(authenticatedUserProvider.future);
        final repo = ref.read(sessionRepositoryProvider(user));
        await repo.closeSession(sessionId: session.id);
        await ref.read(sessionStoreProvider).delete(session.id);
      }
      LogService.log(
        'session closed for ${session.displayTitle}',
        source: 'SessionNotifier',
      );
    } on AppError catch (_) {
    } on NoUser catch (_) {
    } finally {
      state = null;
    }
  }
}

MediaProgress? _latestProgress(MediaProgress? a, MediaProgress? b) {
  if (a == null) return b;
  if (b == null) return a;
  return a.lastUpdate != null &&
          b.lastUpdate != null &&
          a.lastUpdate!.isAfter(b.lastUpdate!)
      ? a
      : b;
}
