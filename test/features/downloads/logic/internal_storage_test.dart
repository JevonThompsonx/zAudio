import 'dart:io';

import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:zaudio/features/downloads/logic/internal_storage_service.dart';

import '../../../fakes/fake_storage_service.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  late Directory root;
  late Directory app;
  late Directory outside;
  final service = InternalStorageService(fakeStorageLocation);

  setUp(() {
    root = Directory.systemTemp.createTempSync('storage');
    app = Directory('${root.path}/app')..createSync();
    outside = Directory('${root.path}/out');
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(
          const MethodChannel('plugins.flutter.io/path_provider'),
          (_) async => app.path,
        );
  });
  tearDown(() => root.deleteSync(recursive: true));

  Future<void> write(String folder, String track) async {
    final sink = await service.getSink(
      relativePath: folder,
      trackPath: track,
      mimeType: null,
    );
    sink.add([1]);
    await sink.close();
  }

  test('a book goes into its folder and can be removed', () async {
    await write('Ann/Road ..x', 'CD 1/01.mp3');
    expect(File('${app.path}/Ann/Road ..x/CD 1/01.mp3').existsSync(), isTrue);
    await service.deleteFolder(relativePath: 'Ann/Road ..x');
    expect(Directory('${app.path}/Ann/Road ..x').existsSync(), isFalse);
  });

  final escapes = <String, (String, String) Function()>{
    'a folder above': () => ('../out', '01.mp3'),
    'a track above': () => ('book', '../../out/01.mp3'),
    'an absolute folder': () => (outside.path, '01.mp3'),
    'an absolute track': () => ('book', '${outside.path}/01.mp3'),
  };
  for (final MapEntry(key: name, value: paths) in escapes.entries) {
    test('a server cannot write to $name', () async {
      final (folder, track) = paths();
      await expectLater(write(folder, track), throwsA(isA<FormatException>()));
      expect(outside.existsSync(), isFalse);
    });
  }

  for (final folder in ['', '.', 'a/..']) {
    test('removing "$folder" does not empty the app', () async {
      final settings = File('${app.path}/settings.hive')
        ..writeAsStringSync('x');
      await expectLater(
        service.deleteFolder(relativePath: folder),
        throwsA(isA<FormatException>()),
      );
      expect(settings.existsSync(), isTrue);
    });
  }

  test('removing a track does not reach out of the app', () async {
    final other = File('${root.path}/other')..writeAsStringSync('x');
    await expectLater(
      service.deleteTrack(relativePath: 'book', trackPath: '../../other'),
      throwsA(isA<FormatException>()),
    );
    expect(other.existsSync(), isTrue);
  });
}
