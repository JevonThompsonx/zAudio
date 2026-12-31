/// Where a piece of AI work ran, most private first. There is no paid tier:
/// nothing here ever allows the server to spend money.
enum AiTier { phone, server }

/// The owner's choice of where AI may run.
enum AiRoute {
  auto([.phone, .server]),
  phoneOnly([.phone]),
  serverOnly([.server]);

  new(this.tiers);

  final List<AiTier> tiers;
}

/// The owner stopped it, or closed the screen that asked.
class AiCancelled implements Exception {
  const new();
}

/// Something went wrong, in words for a person.
class AiException implements Exception {
  const new(this.message);

  final String message;

  @override
  String toString() => message;
}

typedef TierFailure = ({AiTier tier, String reason});

/// The answer, the tier that gave it, and why earlier tiers did not.
class TierResult<T> {
  const new(this.value, this.tier, this.failures);

  final T value;
  final AiTier tier;
  final List<TierFailure> failures;
}

/// No tier answered. Without [failures], none was set up.
class TiersExhausted implements Exception {
  const new(this.failures);

  final List<TierFailure> failures;

  bool get nothingSetUp => failures.isEmpty;

  @override
  String toString() => failures.map((f) => f.reason).join('\n');
}

/// Tries [attempts] in the order of [route]. An attempt that gives null is not
/// set up and is passed over in silence; one that fails is remembered.
Future<TierResult<T>> runTiers<T extends Object>(
  AiRoute route,
  Map<AiTier, Future<T?> Function()> attempts,
) async {
  final failures = <TierFailure>[];
  for (final tier in route.tiers) {
    try {
      final value = await attempts[tier]?.call();
      if (value != null) return TierResult(value, tier, failures);
    } on AiCancelled {
      rethrow;
    } catch (e) {
      failures.add((tier: tier, reason: '$e'));
    }
  }
  throw TiersExhausted(failures);
}
