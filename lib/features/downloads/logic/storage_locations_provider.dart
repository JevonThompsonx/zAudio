import 'package:riverpod_annotation/riverpod_annotation.dart';
import 'package:zaudio/api/abs/abs_api.dart';
import 'package:zaudio/app/models/storage_location.dart';
import 'package:zaudio/app/providers/settings_provider.dart';
import 'package:zaudio/features/downloads/models/download_item.dart';
import 'package:zaudio/shared/helpers/extensions.dart';
import 'package:zaudio/storage/local/downloads_store.dart';

part 'storage_locations_provider.g.dart';

@riverpod
List<StorageLocation> storageLocationsByType(Ref ref, MediaType mediaType) {
  final locations = ref.watch(storageLocationsProvider);
  final DownloadMediaType type = mediaType == .book ? .audiobook : .podcast;
  return locations.where((l) => l.mediaType == type).toList();
}

@riverpod
StorageLocation? preferredDownloadLocation(Ref ref, MediaType mediaType) {
  final locations = ref.watch(storageLocationsByTypeProvider(mediaType));
  final defaultUri = mediaType == .book
      ? ref.watch(defaultDownloadsLocationAudiobooksProvider)
      : ref.watch(defaultDownloadsLocationPodcastsProvider);
  final defaultLocation = locations.firstWhereOrNull(
    (l) => l.uri == defaultUri,
  );
  if (defaultLocation != null) return defaultLocation;
  if (locations.length == 1) return locations.first;
  return null;
}

@riverpod
({int size, int count}) storageSpaceByType(
  Ref ref,
  DownloadMediaType mediaType,
) {
  int size = 0;
  int count = 0;
  final downloads = (ref.watch(downloadsProvider).value ?? const {}).values
      .where((i) => i.mediaType == mediaType)
      .toList();
  for (final d in downloads) {
    size += d.receivedBytes;
    count += 1;
  }
  return (size: size, count: count);
}

@riverpod
int storageBytesByLocation(Ref ref, StorageLocation location) {
  int size = 0;
  final downloads = (ref.watch(downloadsProvider).value ?? const {}).values
      .where((i) => i.folderPath == location.uri)
      .toList();
  for (final d in downloads) {
    size += d.receivedBytes;
  }
  return size;
}
