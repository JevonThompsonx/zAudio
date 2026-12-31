import 'package:dio/dio.dart' show CancelToken;
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:zaudio/app/init.dart';
import 'package:zaudio/app/providers/settings_provider.dart';
import 'package:zaudio/features/ai/logic/phone_model.dart';
import 'package:zaudio/features/ai/logic/services.dart';
import 'package:zaudio/features/ai/logic/tiers.dart';

/// One question for a model: an instruction and the facts it may use. The
/// small model on the phone takes about 2400 letters of both together.
class AiPrompt {
  const new(this.system, this.user, {this.most = 220});

  final String system;
  final String user;

  /// The longest answer, in tokens. A small model that starts to repeat itself
  /// is cut off here.
  final int most;
}

/// Asks a model: on this phone first, then on the owner's server.
class AiReader {
  new({
    required this.route,
    required this.phone,
    this.server,
    AiRoute Function()? routeNow,
  }) : _routeNow = routeNow ?? (() => route);

  final AiRoute route;
  final AiRoute Function() _routeNow;
  final PhoneModel phone;
  final AiServer? server;

  /// Whether the owner allows the server, at this very moment. The phone may
  /// think for a minute, and the choice can change in that time.
  bool get mayUseServer =>
      server != null && _routeNow().tiers.contains(AiTier.server);

  /// [understand] turns the raw answer into what the app works with, or gives
  /// null when it makes no sense; then the next tier is asked.
  Future<TierResult<T>> read<T extends Object>(
    AiPrompt prompt,
    T? Function(String answer) understand, {
    bool writes = false,
    CancelToken? cancel,
  }) {
    T checked(String answer) =>
        understand(answer) ?? (throw AiException(l10n.aiNoSense));

    return runTiers(route, {
      .phone: () async {
        final answer = await phone.ask(
          prompt.system,
          prompt.user,
          most: prompt.most,
          writes: writes,
          cancel: cancel,
        );
        return answer == null ? null : checked(answer);
      },
      .server: () async {
        if (!mayUseServer) return null;
        final answer = await server!.chat(
          prompt.system,
          prompt.user,
          cancel: cancel,
        );
        return checked(answer);
      },
    });
  }
}

final aiReaderProvider = FutureProvider<AiReader>((ref) async {
  final service = await ref.watch(serviceProvider(.ai).future);
  final container = ref.container;
  return AiReader(
    route: ref.watch(aiRouteProvider),
    routeNow: () => container.read(aiRouteProvider),
    phone: ref.watch(phoneModelProvider),
    server: service == null ? null : AiServer(service),
  );
});

/// Whether any allowed tier could answer, to hide what cannot work.
final aiReadyProvider = Provider.autoDispose<bool>((ref) {
  final tiers = ref.watch(aiRouteProvider).tiers;
  final server = ref.watch(serviceProvider(.ai)).value;
  final models = ref.watch(phoneModelsProvider).value ?? const [];
  return (tiers.contains(AiTier.server) && server != null) ||
      (tiers.contains(AiTier.phone) &&
          models.any((m) => m.state == .installed));
});
