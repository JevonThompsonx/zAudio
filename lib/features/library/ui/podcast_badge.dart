import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:zaudio/api/abs/models/models.dart';
import 'package:zaudio/app/providers/settings_provider.dart';
import 'package:zaudio/shared/helpers/abs_model_extensions.dart';
import 'package:zaudio/shared/widgets/stack_badge.dart';
import 'package:zaudio/storage/local/downloads_store.dart';

class PodcastBadge extends ConsumerWidget {
  const new({super.key, required this.item});

  final LibraryItem item;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    if (!item.isPodcast) return const SizedBox.shrink();

    final type = ref.watch(podcastBadgeTypeProvider);
    if (type == .none) return const SizedBox.shrink();

    final dCountAsync = ref.watch(completeDownloadsByPrefixProvider(item.id));
    final count = switch (type) {
      .total => item.media.map(
        book: (_) => null,
        podcast: (m) => m.numEpisodes,
      ),
      .unfinished => item.numEpisodesIncomplete,
      .downloaded => dCountAsync.value,
      .none => null,
    };

    if (count == null || count == 0) return const SizedBox.shrink();

    return StackBadge(count);
  }
}
