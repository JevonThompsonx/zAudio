import 'dart:ui' show SemanticsAction;

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:zaudio/app/providers/settings_provider.dart';
import 'package:zaudio/features/player/logic/audio_handler.dart';
import 'package:zaudio/features/player/logic/audio_providers.dart';
import 'package:zaudio/features/player/logic/player_theme.dart';
import 'package:zaudio/features/player/models/app_playback_state.dart';
import 'package:zaudio/features/player/ui/play_button.dart';
import 'package:zaudio/features/player/ui/seek_button.dart';
import 'package:zaudio/features/player/ui/speed_button.dart';

import '../../../helpers/init_globals.dart';

class _Handler extends Fake implements AppAudioHandler;

void main() {
  setUpAll(() async {
    await initGlobals();
    audioHandler = _Handler();
  });
  tearDownAll(disposeGlobals);

  Future<void> show(
    WidgetTester tester,
    Widget child, {
    bool playing = false,
    AppPlaybackStatus status = .ready,
  }) async {
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          isPlayingProvider.overrideWithValue(playing),
          playbackStatusProvider.overrideWithValue(AsyncData(status)),
          playerThemeActiveProvider.overrideWithValue(false),
          skipForwardProvider.overrideWithValue(const Duration(seconds: 30)),
          skipBackwardProvider.overrideWithValue(const Duration(seconds: 10)),
        ],
        child: MaterialApp(
          home: Scaffold(
            body: Center(
              child: SizedBox(height: 300, width: 300, child: child),
            ),
          ),
        ),
      ),
    );
    await tester.pump(const Duration(milliseconds: 500));
  }

  for (final (name, button) in const [
    ('small', Center(child: PlayButton())),
    ('big', PlayButtonBig()),
  ]) {
    for (final (playing, status, label) in const [
      (false, AppPlaybackStatus.ready, 'Play'),
      (true, AppPlaybackStatus.ready, 'Pause'),
      (false, AppPlaybackStatus.completed, 'Replay'),
      (false, AppPlaybackStatus.error, 'Error, Play'),
      (false, AppPlaybackStatus.buffering, 'Loading'),
    ]) {
      testWidgets('the $name play button says $label', (tester) async {
        await show(tester, button, playing: playing, status: status);
        final data = tester.getSemantics(find.bySemanticsLabel(label));
        expect(data, isSemantics(label: label, isButton: true));
        expect(
          data.getSemanticsData().hasAction(SemanticsAction.tap),
          status != .buffering,
        );
      });
    }
  }

  testWidgets('seek buttons say where to and how far', (tester) async {
    await show(
      tester,
      const Column(
        children: [
          AppSeekButton(isForward: false),
          Expanded(child: AppSeekButtonBig(isForward: true)),
        ],
      ),
    );
    expect(find.bySemanticsLabel(RegExp(r'Skip back\s10')), findsOneWidget);
    expect(find.bySemanticsLabel(RegExp(r'Skip forward\s30')), findsOneWidget);
    await expectLater(tester, meetsGuideline(labeledTapTargetGuideline));
  });

  testWidgets('speed buttons have names', (tester) async {
    await show(tester, SpeedSheet(speed: 1, onChanged: (_) {}));
    await expectLater(tester, meetsGuideline(labeledTapTargetGuideline));
  });
}
