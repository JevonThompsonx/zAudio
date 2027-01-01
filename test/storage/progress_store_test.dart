import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:hive_ce/hive.dart';
import 'package:zaudio/api/abs/abs_api.dart';
import 'package:zaudio/storage/hive/boxes.dart';
import 'package:zaudio/storage/local/progress_store.dart';

MediaProgress _progress(String item, int seconds) => MediaProgress.fromJson({
  'id': 'p-$item',
  'userId': 'u',
  'libraryItemId': item,
  'mediaItemId': 'm-$item',
  'mediaItemType': 'book',
  'duration': 36000,
  'progress': .5,
  'currentTime': seconds,
  'isFinished': false,
  'hideFromContinueListening': false,
  'lastUpdate': 1700000000000,
  'startedAt': 1700000000000,
});

void main() {
  late Directory dir;
  const store = ProgressStore(userId: 'u');
  late List<Map<String, int>> seen;

  setUp(() async {
    dir = await Directory.systemTemp.createTemp('progress_store');
    Hive.init(dir.path);
    await Hive.openLazyBox<String>(userMediaProgressBoxName);
    seen = [];
  });
  tearDown(() async {
    await Hive.close();
    await dir.delete(recursive: true);
  });

  Future<void> settle() =>
      Future<void>.delayed(const Duration(milliseconds: 50));

  Future<void> listen() async {
    final sub = store.watch().listen(
      (map) => seen.add({
        for (final MapEntry(:key, :value) in map.entries)
          key: value.currentTime!.inSeconds,
      }),
    );
    addTearDown(sub.cancel);
    await settle();
  }

  test('starts with what is stored, then passes on each change', () async {
    await store.put(_progress('a', 1));
    await listen();
    await store.put(_progress('a', 2));
    await settle();
    await store.put(_progress('b', 3));
    await settle();
    expect(seen, [
      {'a': 1},
      {'a': 2},
      {'a': 2, 'b': 3},
    ]);
  });

  test('the list of the server arrives complete, in few steps', () async {
    await store.putAll([_progress('a', 1), _progress('gone', 1)]);
    await listen();
    await store.putAll([
      _progress('a', 5),
      for (var i = 0; i < 200; i++) _progress('n$i', i),
    ]);
    await settle();
    expect(seen.length, lessThan(5));
    expect(seen.last, {'a': 5, for (var i = 0; i < 200; i++) 'n$i': i});
  });

  test('another user does not wake it', () async {
    await listen();
    await const ProgressStore(userId: 'other').put(_progress('a', 1));
    await settle();
    expect(seen, [isEmpty]);
  });
}
