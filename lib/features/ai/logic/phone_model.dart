import 'dart:async';

import 'package:dio/dio.dart' show CancelToken;
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:zaudio/features/ai/logic/tiers.dart';

enum PhoneModelState { missing, downloading, installed }

/// A model from the catalogue in `LocalModels.kt`, and how it is on this phone.
class PhoneModelInfo {
  const new({
    required this.id,
    required this.credit,
    required this.bytes,
    required this.done,
    required this.state,
    required this.writes,
    required this.tooBig,
    this.error,
  });

  factory fromMap(Map<Object?, Object?> map) => PhoneModelInfo(
    id: map['id']! as String,
    credit: map['credit']! as String,
    bytes: map['bytes']! as int,
    done: map['done']! as int,
    state: PhoneModelState.values.byName(map['state']! as String),
    writes: map['writes']! as bool,
    tooBig: map['tooBig']! as bool,
    error: map['error'] as String?,
  );

  final String id;
  final String credit;
  final int bytes;

  /// Bytes on the phone, for a download that runs or waits.
  final int done;
  final PhoneModelState state;

  /// Whether its own sentences can be trusted. The small one only sorts wishes.
  final bool writes;

  /// This phone has less memory than the model wants.
  final bool tooBig;
  final String? error;
}

/// The language model that runs on this phone.
class PhoneModel {
  const new();

  static const _channel = MethodChannel('com.jsquared.zaudio/local_ai');
  static const _models = EventChannel('com.jsquared.zaudio/local_ai/models');
  static var _calls = 0;

  Stream<List<PhoneModelInfo>> watch() => _models.receiveBroadcastStream().map(
    (list) => [
      for (final map in list as List<Object?>)
        PhoneModelInfo.fromMap(map! as Map<Object?, Object?>),
    ],
  );

  Future<void> download(String id) =>
      _channel.invokeMethod('download', {'id': id});

  /// Keeps what was downloaded, so that it can go on later.
  Future<void> pause(String id) => _channel.invokeMethod('pause', {'id': id});

  Future<void> delete(String id) => _channel.invokeMethod('delete', {'id': id});

  /// Null when there is no model for this on the phone. [writes] asks for one
  /// whose own sentences can be trusted.
  Future<String?> ask(
    String system,
    String user, {
    required int most,
    bool writes = false,
    String? model,
    CancelToken? cancel,
  }) async {
    if (cancel?.isCancelled ?? false) throw const AiCancelled();
    final call = ++_calls;
    if (cancel != null) {
      unawaited(
        cancel.whenCancel.then(
          (_) => _channel.invokeMethod<void>('cancel', {'call': call}),
        ),
      );
    }
    try {
      return await _channel.invokeMethod<String>('generate', {
        'call': call,
        'system': system,
        'user': user,
        'most': most,
        'writes': writes,
        'model': model,
      });
    } on MissingPluginException {
      return null;
    } on PlatformException catch (e) {
      if (e.code == 'cancelled') throw const AiCancelled();
      throw AiException(e.message ?? e.code);
    }
  }
}

final phoneModelProvider = Provider((ref) => const PhoneModel());

final phoneModelsProvider = StreamProvider.autoDispose<List<PhoneModelInfo>>(
  (ref) => ref.watch(phoneModelProvider).watch(),
);
