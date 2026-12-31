import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:zaudio/features/ai/logic/assistant_providers.dart';
import 'package:zaudio/features/home/logic/shelves_provider.dart';
import 'package:zaudio/features/library/logic/library_items_provider.dart';

/// The server has no event for every change, so read the lists again.
void refreshLibraryLists(ProviderContainer container) {
  container
    ..invalidate(libraryItemsProvider)
    ..invalidate(allLibraryItemsProvider)
    ..invalidate(rawShelvesProvider)
    ..invalidate(assistantItemsProvider);
}
