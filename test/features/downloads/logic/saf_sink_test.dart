import 'dart:typed_data';

import 'package:flutter_test/flutter_test.dart';
import 'package:saf_stream/saf_stream.dart';
import 'package:saf_stream/saf_stream_platform_interface.dart';
import 'package:zaudio/features/downloads/logic/saf_storage_service.dart';

/// A card that is full after [room] pieces.
class _FullCard extends Fake implements SafStream {
  new(this.room);

  int room;
  var ended = false;

  @override
  Future<SafWriteStreamInfo> startWriteStream(
    String treeUri,
    String fileName,
    String mime, {
    bool? overwrite,
    bool? append,
  }) async => SafWriteStreamInfo('1', SafNewFile(Uri(), fileName));

  @override
  Future<void> writeChunk(String session, Uint8List data) async {
    if (room-- <= 0) throw Exception('ENOSPC');
  }

  @override
  Future<void> endWriteStream(String session) async => ended = true;
}

void main() {
  test('a piece that could not be written fails the file', () async {
    final card = _FullCard(1);
    final sink = SafStreamSinkAdapter('folder', saf: card);
    await sink.init('a.mp3', null);
    sink
      ..add([1])
      ..add([2]);
    await pumpEventQueue();

    await expectLater(sink.close(), throwsException);
    expect(card.ended, isTrue);
  });

  test('a file that fits closes', () async {
    final sink = SafStreamSinkAdapter('folder', saf: _FullCard(2));
    await sink.init('a.mp3', null);
    sink.add([1]);
    await sink.close();
  });
}
