import 'dart:typed_data';

import 'package:dio/dio.dart' show CancelToken;
import 'package:zaudio/features/ai/logic/phone_model.dart';
import 'package:zaudio/features/ai/logic/services.dart';

typedef Answer = Future<String> Function(String system, String user);

/// A phone with a small model, a large one, or none.
class FakePhoneModel extends PhoneModel {
  new({this.small, this.large, this.models = const []});

  final Answer? small;
  final Answer? large;
  final List<PhoneModelInfo> models;
  final actions = <String>[];

  @override
  Stream<List<PhoneModelInfo>> watch() => Stream.value(models);

  @override
  Future<void> download(String id) async => actions.add('download $id');

  @override
  Future<void> pause(String id) async => actions.add('pause $id');

  @override
  Future<void> delete(String id) async => actions.add('delete $id');

  @override
  Future<String?> ask(
    String system,
    String user, {
    required int most,
    bool writes = false,
    String? model,
    CancelToken? cancel,
  }) async => (writes ? large : small ?? large)?.call(system, user);
}

class FakeAiServer extends AiServer {
  new({this.answer, this.heard = ''}) : super(const Service('http://ai', 'k'));

  final Answer? answer;
  final String heard;
  final calls = <String>[];

  @override
  Future<String?> textModel() async => 'model';

  @override
  Future<void> warm({CancelToken? cancel}) async => calls.add('warm');

  @override
  Future<String> transcribe(Uint8List audio, {CancelToken? cancel}) async {
    calls.add('transcribe');
    return heard;
  }

  @override
  Future<String> chat(String system, String user, {CancelToken? cancel}) async {
    calls.add('chat');
    return answer!(system, user);
  }
}

/// Keeps the servers in memory instead of the phone's secure storage.
class FakeServiceStore extends ServiceStore {
  new([this.saved = const {}]);

  Map<ServiceKind, Service> saved;

  @override
  Future<Service?> read(ServiceKind kind) async => saved[kind];

  @override
  Future<void> write(ServiceKind kind, String url, String key) async {
    saved = {...saved}..remove(kind);
    if (url.isNotEmpty) saved[kind] = Service(url, key);
  }
}
