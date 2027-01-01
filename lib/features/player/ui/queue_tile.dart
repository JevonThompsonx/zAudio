import 'package:flutter/semantics.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:zaudio/app/config/constants.dart';
import 'package:zaudio/app/init.dart';
import 'package:zaudio/features/library/ui/image_widget.dart';
import 'package:zaudio/features/player/logic/queue_providers.dart';
import 'package:zaudio/features/player/logic/session_notifier.dart';
import 'package:zaudio/features/player/models/queue_state.dart';
import 'package:zaudio/shared/helpers/abs_model_extensions.dart';
import 'package:zaudio/shared/widgets/marquee_text.dart';

class QueueTile extends ConsumerWidget {
  const new({required super.key, required this.item, required this.index});

  final QueueItem item;
  final int index;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final scheme = Theme.of(context).colorScheme;
    final textTheme = Theme.of(context).textTheme;
    final isCurrent = ref.watch(
      sessionProvider.select(
        (s) =>
            s?.libraryItemId == item.itemId && s?.episodeId == item.episodeId,
      ),
    );

    final title =
        (item.episode != null
            ? item.episode?.title
            : item.libraryItem?.title) ??
        l10n.noTitle;

    final subtitle = item.episode != null
        ? item.libraryItem?.title ?? l10n.noTitle
        : item.libraryItem?.authorName ?? l10n.noAuthor;

    final tile = InkWell(
      onTap: isCurrent
          ? null
          : () => ref.read(queueProvider.notifier).playFromIndex(index),
      child: DecoratedBox(
        decoration: BoxDecoration(
          color: isCurrent
              ? scheme.primaryContainer.withValues(alpha: 0.3)
              : null,
        ),
        child: Padding(
          padding: const .symmetric(horizontal: 16, vertical: 8),
          child: Row(
            children: [
              SizedBox.square(
                dimension: imgSizeInMiniPlayer,
                child: ClipRRect(
                  borderRadius: .circular(kRadiusXs),
                  child: ImageWidget(
                    id: item.itemId,
                    type: .item,
                    inList: true,
                  ),
                ),
              ),
              const SizedBox(width: 8),
              Expanded(
                child: Column(
                  mainAxisAlignment: .center,
                  crossAxisAlignment: .start,
                  children: [
                    MarqueeText(
                      title,
                      style: textTheme.bodyLarge?.copyWith(
                        fontWeight: isCurrent
                            ? FontWeight.w600
                            : FontWeight.normal,
                        color: scheme.onSurface,
                      ),
                    ),
                    MarqueeText(
                      subtitle,
                      style: textTheme.bodyMedium?.copyWith(
                        color: scheme.onSurfaceVariant,
                      ),
                    ),
                  ],
                ),
              ),
              const SizedBox(width: 8),
              ReorderableDragStartListener(
                index: index,
                child: Padding(
                  padding: const .all(12),
                  child: Icon(
                    Icons.drag_indicator_rounded,
                    color: scheme.onSurfaceVariant.withValues(alpha: 0.6),
                  ),
                ),
              ),
            ],
          ),
        ),
      ),
    );

    if (isCurrent) return tile;
    void remove() {
      final count = ref.read(queueProvider.notifier).removeAt(index);
      if (count == 0) {
        Navigator.of(context).pop();
      }
    }

    return Dismissible(
      key: ValueKey(mediaItemIdKey(item.itemId, item.episodeId)),
      direction: .startToEnd,
      background: Container(
        color: scheme.error,
        alignment: Alignment.centerLeft,
        padding: const .symmetric(horizontal: 24),
        child: Icon(Icons.delete_outline, color: scheme.onError),
      ),
      onDismissed: (_) => remove(),
      // A swipe is not possible with a screen reader.
      child: Semantics(
        customSemanticsActions: {
          CustomSemanticsAction(label: l10n.remove): remove,
        },
        child: tile,
      ),
    );
  }
}
