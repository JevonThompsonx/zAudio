import 'dart:async';

import 'package:riverpod_annotation/riverpod_annotation.dart';
import 'package:zaudio/api/abs/abs_api.dart';
import 'package:zaudio/app/providers/api_providers.dart';
import 'package:zaudio/app/providers/settings_provider.dart';

part 'collection_events_provider.g.dart';

@Riverpod(keepAlive: true)
Stream<Collection> collectionAdded(Ref ref) async* {
  final user = ref.watch(currentUserProvider);
  if (user == null) return;
  final socket = await ref.watch(socketApiProvider(user).future);
  yield* socket.collectionEvents.onCollectionAdded;
}

@Riverpod(keepAlive: true)
Stream<Collection> collectionUpdated(Ref ref) async* {
  final user = ref.watch(currentUserProvider);
  if (user == null) return;
  final socket = await ref.watch(socketApiProvider(user).future);
  yield* socket.collectionEvents.onCollectionUpdated;
}

@Riverpod(keepAlive: true)
Stream<Collection> collectionRemoved(Ref ref) async* {
  final user = ref.watch(currentUserProvider);
  if (user == null) return;
  final socket = await ref.watch(socketApiProvider(user).future);
  yield* socket.collectionEvents.onCollectionRemoved;
}
