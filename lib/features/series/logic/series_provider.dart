import 'package:riverpod_annotation/riverpod_annotation.dart';
import 'package:zaudio/api/abs/abs_api.dart';
import 'package:zaudio/app/providers/authenticated_user_provider.dart';
import 'package:zaudio/app/providers/media_progress_map_provider.dart';
import 'package:zaudio/app/providers/repository_providers.dart';
import 'package:zaudio/app/providers/user_provider.dart';
import 'package:zaudio/features/library/logic/active_library_provider.dart';
import 'package:zaudio/shared/helpers/abs_model_extensions.dart';
import 'package:zaudio/shared/helpers/extensions.dart';

part 'series_provider.g.dart';

@riverpod
Future<Series> series(Ref ref, String seriesId) async {
  final libraryId = (await ref.watch(activeLibraryDetailsProvider.future))
      .library
      .id;
  final user = await ref.watch(authenticatedUserProvider.future);
  final repo = ref.watch(libraryRepositoryProvider(user));
  final progressMap = await ref.watch(mediaProgressMapProvider.future);

  final results = await Future.wait([
    repo.getItems(
      libraryId,
      LibraryItemsRequestParams(filter: SeriesFilter(seriesId)),
    ),
    repo.getSeriesById(libraryId, seriesId),
  ]);

  final items = (results[0] as LibraryItemsResponse).results;
  final series = results[1] as Series;

  return series.copyWith(
    books: items
        .map(
          (i) => i.copyWith(
            seriesSequence: i.series
                .firstWhereOrNull((s) => s.id == seriesId)
                ?.sequence,
            userMediaProgress: progressMap[i.id],
          ),
        )
        .toList(),
  );
}

@riverpod
bool addToContinueSeries(Ref ref, String seriesId) {
  final user = ref.watch(serverUserProvider).value;
  if (user == null) return false;
  return user.seriesHideFromContinueListening.contains(seriesId);
}
