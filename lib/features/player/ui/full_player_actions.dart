import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:zaudio/api/abs/abs_api.dart';
import 'package:zaudio/app/models/enums.dart';
import 'package:zaudio/app/providers/settings_provider.dart';
import 'package:zaudio/features/equalizer/ui/equalizer_sheet.dart';
import 'package:zaudio/features/player/logic/session_extensions.dart';
import 'package:zaudio/features/player/ui/bookmarks_sheet.dart';
import 'package:zaudio/features/player/ui/chapters_button.dart';
import 'package:zaudio/features/player/ui/history_button.dart';
import 'package:zaudio/features/player/ui/queue_sheet.dart';
import 'package:zaudio/features/player/ui/sleep_button.dart';
import 'package:zaudio/features/player/ui/speed_button.dart';
import 'package:zaudio/features/player/ui/volume_button.dart';

extension WidgetX on FullPlayerActions {
  Widget? widget(
    BuildContext context,
    PlaybackSession session, {
    bool inOverflow = false,
  }) => switch (this) {
    .history => HistoryButton(
      itemId: session.libraryItemId,
      episodeId: session.episodeId,
      inOverflow: inOverflow,
    ),
    .chapters => ChaptersActionButton(session: session, inOverflow: inOverflow),
    .sleep => SleepButton(inOverflow: inOverflow),
    .speed => SpeedButton(inOverflow: inOverflow),
    .volume => VolumeButton(inOverflow: inOverflow),
    .bookmarks => BookmarkButton(
      itemId: session.libraryItemId,
      isPodcast: session.isPodcastEpisode,
      inOverflow: inOverflow,
    ),
    .equalizer => EqualizerButton(inOverflow: inOverflow),
    .queue => QueueButton(inOverflow: inOverflow),
  };
}

class FullPlayerActionsWidget extends ConsumerWidget {
  const new(this.session, {super.key});

  final PlaybackSession session;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final pinned = ref.watch(pinnedPlayerActionsProvider);

    return Row(
      mainAxisAlignment: .spaceAround,
      children: pinned
          .map((a) => a.widget(context, session))
          .whereType<Widget>()
          .toList(),
    );
  }
}
