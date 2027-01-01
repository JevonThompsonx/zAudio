import 'dart:io';

import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:zaudio/features/android_auto/logic/cover_links.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  late Directory dir;

  setUp(() {
    dir = Directory.systemTemp.createTempSync('cover_links');
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(
          const MethodChannel('plugins.flutter.io/path_provider'),
          (_) async => dir.path,
        );
  });
  tearDown(() => dir.deleteSync(recursive: true));

  File key() => File('${dir.path}/$coverKeyName');

  test('signs in the way CoverLinks.kt checks', () async {
    // The same values are in CoverLinksTest.kt.
    key().writeAsStringSync('MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=');
    await setupCoverLinks();

    expect(wrapContentUri(Uri.parse('file:///cover.jpg')).pathSegments, [
      'ZmlsZTovLy9jb3Zlci5qcGc',
      'b5cfe492e6b4eaede6fa3fcc9d9aba8b0a308f7a55a07843a493789839476ec1',
    ]);
  });

  test('keeps its key, and replaces a broken one', () async {
    await setupCoverLinks();
    final first = key().readAsStringSync();
    await setupCoverLinks();
    expect(key().readAsStringSync(), first);

    key().writeAsStringSync('');
    await setupCoverLinks();
    expect(key().readAsStringSync(), hasLength(44));
  });
}
