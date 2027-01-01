import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:zaudio/app/config/constants.dart';
import 'package:zaudio/app/init.dart';
import 'package:zaudio/features/player/logic/audio_providers.dart';
import 'package:zaudio/features/player/logic/player_theme.dart';
import 'package:zaudio/features/player/models/app_playback_state.dart';
import 'package:zaudio/shared/widgets/waveform.dart';

/// What the button does now, for a screen reader.
Widget _named(
  AppPlaybackStatus? status, {
  required bool isPlaying,
  required Widget child,
}) => Semantics(
  button: true,
  enabled: status != .buffering,
  label: switch (status) {
    .buffering => l10n.loading,
    .completed => l10n.replay,
    .error => '${l10n.error}, ${l10n.play}',
    _ => isPlaying ? l10n.pause : l10n.play,
  },
  child: child,
);

class PlayButton extends ConsumerWidget {
  const new({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final isPlaying = ref.watch(isPlayingProvider);
    final playbackStatus = ref.watch(playbackStatusProvider).value;
    final scheme = Theme.of(context).colorScheme;
    final iconColor = scheme.onInverseSurface;

    return _named(
      playbackStatus,
      isPlaying: isPlaying,
      child: InkWell(
        splashFactory: NoSplash.splashFactory,
        highlightColor: Colors.transparent,
        onTap: switch (playbackStatus) {
          .buffering => null,
          .completed => audioHandler.seekToStart,
          _ => audioHandler.togglePlay,
        },
        child: AnimatedContainer(
          duration: kDurationMd,
          curve: Curves.easeIn,
          width: 80,
          height: 80,
          decoration: BoxDecoration(
            color: scheme.inverseSurface,
            borderRadius: .circular(40),
          ),
          child: Center(
            child: AnimatedSwitcher(
              duration: kDurationSm,
              transitionBuilder: (child, animation) {
                return ScaleTransition(scale: animation, child: child);
              },
              child: switch (playbackStatus) {
                .buffering => RandomWaveform(
                  key: ValueKey(playbackStatus),
                  color: iconColor,
                  barCount: 6,
                ),
                .completed => Icon(
                  Icons.replay_rounded,
                  key: ValueKey(playbackStatus),
                  size: 45,
                  color: iconColor,
                ),
                .error => Icon(
                  Icons.error_outline_rounded,
                  key: ValueKey(playbackStatus),
                  size: 45,
                  color: scheme.error,
                ),
                _ => Icon(
                  isPlaying ? Icons.pause_rounded : Icons.play_arrow_rounded,
                  key: ValueKey(isPlaying),
                  size: 45,
                  color: iconColor,
                ),
              },
            ),
          ),
        ),
      ),
    );
  }
}

class PlayButtonBig extends ConsumerWidget {
  const new({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final isPlaying = ref.watch(isPlayingProvider);
    final playbackStatus = ref.watch(playbackStatusProvider).value;
    final isNone = !ref.watch(playerThemeActiveProvider);
    final scheme = Theme.of(context).colorScheme;
    final iconColor = isNone
        ? scheme.onInverseSurface
        : scheme.primaryContainer;

    return _named(
      playbackStatus,
      isPlaying: isPlaying,
      child: Material(
        color: isNone ? scheme.inverseSurface : scheme.onPrimaryContainer,
        shape: RoundedRectangleBorder(borderRadius: .circular(kRadius)),
        clipBehavior: .antiAlias,
        child: InkWell(
          onTap: switch (playbackStatus) {
            .buffering => null,
            .completed => audioHandler.seekToStart,
            _ => audioHandler.togglePlay,
          },
          child: Align(
            child: switch (playbackStatus) {
              .buffering => RandomWaveform(color: iconColor),
              .completed => Icon(
                Icons.replay_rounded,
                key: ValueKey(playbackStatus),
                size: 44,
                color: iconColor,
              ),
              .error => Icon(
                Icons.error_outline_rounded,
                key: ValueKey(playbackStatus),
                size: 44,
                color: scheme.error,
              ),
              _ => Icon(
                isPlaying ? Icons.pause_rounded : Icons.play_arrow_rounded,
                key: ValueKey(isPlaying),
                size: 44,
                color: iconColor,
              ),
            },
          ),
        ),
      ),
    );
  }
}
