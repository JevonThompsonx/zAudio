import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';
import 'package:zaudio/app/init.dart';
import 'package:zaudio/app/providers/settings_provider.dart';
import 'package:zaudio/features/author/logic/author_provider.dart';
import 'package:zaudio/features/library/ui/items_grid_view.dart';
import 'package:zaudio/features/library/ui/items_list_view.dart';
import 'package:zaudio/shared/widgets/error_retry.dart';
import 'package:zaudio/shared/widgets/waveform.dart';

class StandaloneBooks extends ConsumerWidget {
  const new({super.key, required this.id});

  final String id;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final authorAsync = ref.watch(authorProvider(id));
    final mode = ref.watch(libraryDisplayModeProvider);

    return Scaffold(
      appBar: AppBar(
        leading: IconButton(
          tooltip: MaterialLocalizations.of(context).backButtonTooltip,
          onPressed: () => context.pop(),
          icon: const Icon(Icons.arrow_back),
        ),
        title: Text(l10n.books, style: Theme.of(context).textTheme.titleMedium),
      ),
      body: authorAsync.when(
        data: (author) {
          final items = author.libraryItems ?? [];
          return mode == .listView
              ? ItemsListView(items)
              : ItemsGridView(items);
        },
        loading: () => const Center(child: RandomWaveform()),
        error: (e, _) => ErrorRetryWidget(
          e.toString(),
          onRetry: () => ref.invalidate(authorProvider(id)),
        ),
      ),
    );
  }
}
