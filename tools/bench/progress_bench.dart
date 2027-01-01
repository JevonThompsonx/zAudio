// Times what the stored progress costs at every start: the server's list is
// saved while the app watches the store.
//   flutter test tools/bench/progress_bench.dart
// Every line: entries, then median, p95, min, max and interquartile range in
// ms, and how many maps the watcher got. Compare two runs with each other.
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:hive_ce/hive.dart';
import 'package:zaudio/api/abs/abs_api.dart';
import 'package:zaudio/storage/hive/boxes.dart';
import 'package:zaudio/storage/local/progress_store.dart';

const _runs = 10;

MediaProgress _progress(int i) => MediaProgress.fromJson({
  'id': 'p$i',
  'userId': 'u',
  'libraryItemId': 'item-$i',
  'mediaItemId': 'media-$i',
  'mediaItemType': 'book',
  'duration': 36000,
  'progress': .5,
  'currentTime': 18000 + i,
  'isFinished': false,
  'hideFromContinueListening': false,
  'lastUpdate': 1700000000000 + i,
  'startedAt': 1700000000000,
});

void main() {
  late Directory dir;
  setUp(() async {
    dir = await Directory.systemTemp.createTemp('progress_bench');
    Hive.init(dir.path);
    await Hive.openLazyBox<String>(userMediaProgressBoxName);
  });
  tearDown(() async {
    await Hive.close();
    await dir.delete(recursive: true);
  });

  for (final size in [300, 3000]) {
    test('$size', () async {
      const store = ProgressStore(userId: 'u');
      final server = [for (var i = 0; i < size; i++) _progress(i)];
      await store.putAll(server);

      final times = <double>[];
      var maps = 0;
      for (var run = -2; run < _runs; run++) {
        var last = <String, MediaProgress>{};
        var got = 0;
        final changed = server[run + 2].copyWith(
          currentTime: Duration(seconds: run + 100),
        );
        final watch = Stopwatch()..start();
        final sub = store.watch().listen((map) {
          last = map;
          got++;
        });
        await pumpEventQueue();
        while (last.length < size) {
          await Future<void>.delayed(Duration.zero);
        }
        await store.putAll([...server]..[run + 2] = changed);
        while (last['item-${run + 2}']?.currentTime != changed.currentTime) {
          await Future<void>.delayed(Duration.zero);
        }
        await pumpEventQueue();
        if (run >= 0) times.add(watch.elapsedMicroseconds / 1000);
        maps = got;
        await sub.cancel();
        await store.putAll(server);
      }
      times.sort();
      String at(double part) =>
          times[((_runs - 1) * part).round()].toStringAsFixed(1);
      stdout.writeln(
        '$size entries  median ${at(.5)}  p95 ${at(.95)}  min ${at(0)}  '
        'max ${at(1)}  iqr ${at(.75)}-${at(.25)}  maps $maps',
      );
    });
  }
}
