import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:zaudio/api/abs/abs_api.dart';
import 'package:zaudio/app/init.dart';
import 'package:zaudio/app/models/chapter.dart';
import 'package:zaudio/features/item/ui/chapter_list.dart';
import 'package:zaudio/features/player/logic/audio_providers.dart';

extension on Chapter {
  BookChapter toBookChapter() =>
      BookChapter(id: index, start: start, end: end, title: title);
}

class ChaptersActionButton extends ConsumerWidget {
  const new({super.key, required this.session, required this.inOverflow});

  final PlaybackSession session;
  final bool inOverflow;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final chapters = ref.watch(chapterListProvider);
    void openSheet(BuildContext ctx) => showChapterListSheet(
      ctx,
      chapters: chapters.map((c) => c.toBookChapter()).toList(),
      itemId: session.libraryItemId,
      episodeId: session.episodeId,
      itemTitle: session.displayTitle ?? l10n.noTitle,
    );

    if (inOverflow) {
      return ListTile(
        title: Text(l10n.chapters),
        leading: const Icon(Icons.list_rounded),
        trailing: Text('${chapters.length}'),
        onTap: () {
          final navigator = Navigator.of(context)..pop();
          WidgetsBinding.instance.addPostFrameCallback(
            (_) => openSheet(navigator.context),
          );
        },
      );
    }

    return IconButton(
      icon: const Icon(Icons.list_rounded),
      tooltip: l10n.chapters,
      onPressed: () => openSheet(context),
    );
  }
}
