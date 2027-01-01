import 'package:material_ui/material_ui.dart';
import 'package:zaudio/app/init.dart';
import 'package:zaudio/features/player/logic/audio_providers.dart';
import 'package:zaudio/features/player/ui/play_button.dart';
import 'package:zaudio/features/player/ui/seek_button.dart';

class ButtonLayoutDefault extends StatelessWidget {
  const new({super.key});

  @override
  Widget build(BuildContext context) {
    return Row(
      mainAxisAlignment: .spaceEvenly,
      children: [
        IconButton(
          tooltip: l10n.previous,
          icon: const Icon(Icons.skip_previous, size: 36),
          padding: .zero,
          constraints: const .tightFor(width: 56, height: 56),
          onPressed: audioHandler.skipToPrevious,
        ),
        const AppSeekButton(isForward: false),
        const PlayButton(),
        const AppSeekButton(isForward: true),
        IconButton(
          tooltip: l10n.next,
          icon: const Icon(Icons.skip_next, size: 36),
          padding: .zero,
          constraints: const .tightFor(width: 56, height: 56),
          onPressed: audioHandler.skipToNext,
        ),
      ],
    );
  }
}
