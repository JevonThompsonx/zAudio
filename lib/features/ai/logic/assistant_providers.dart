import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:zaudio/api/abs/abs_api.dart';
import 'package:zaudio/app/providers/authenticated_user_provider.dart';
import 'package:zaudio/app/providers/media_progress_map_provider.dart';
import 'package:zaudio/app/providers/repository_providers.dart';
import 'package:zaudio/features/ai/logic/book_info.dart';
import 'package:zaudio/features/library/logic/active_library_provider.dart';

/// Read once from the server. Kept apart from the progress, which changes every
/// few seconds while something plays.
final assistantItemsProvider = FutureProvider.autoDispose<List<LibraryItem>>((
  ref,
) async {
  final library = await ref.watch(activeLibraryDetailsProvider.future);
  final user = await ref.watch(authenticatedUserProvider.future);
  return ref
      .watch(libraryRepositoryProvider(user))
      .getAllItems(
        library.library.id,
        const LibraryItemsRequestParams(minified: true),
      );
});

/// Every book of the chosen library, whatever the library screen filters.
final assistantBooksProvider = FutureProvider.autoDispose<List<BookInfo>>((
  ref,
) async {
  final items = await ref.watch(assistantItemsProvider.future);
  final progress = await ref.watch(mediaProgressMapProvider.future);
  return [for (final item in items) ?BookInfo.of(item, progress[item.id])];
});
