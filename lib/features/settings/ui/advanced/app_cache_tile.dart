import 'dart:developer';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:zaudio/app/init.dart';
import 'package:zaudio/app/providers/settings_provider.dart';
import 'package:zaudio/features/settings/logic/cache_notifier.dart';
import 'package:zaudio/shared/helpers/helpers.dart';
import 'package:zaudio/shared/widgets/waveform.dart';

class AppCacheTile extends ConsumerWidget {
  const new({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final cacheAsync = ref.watch(cacheSizeProvider);
    final useBinary = ref.watch(useBinaryBytesProvider);

    return ListTile(
      leading: const Icon(Icons.cached),
      title: Text(l10n.appCache),
      subtitle: cacheAsync.when(
        data: (size) => Text(formatBytes(size, useBinary: useBinary)),
        loading: () => const RandomWaveform(barMaxHeight: 16, barCount: 8),
        error: (err, _) {
          log('app cache error: $err');
          return Icon(Icons.error, color: Theme.of(context).colorScheme.error);
        },
      ),
      trailing: IconButton(
        tooltip: l10n.delete,
        icon: const Icon(Icons.delete_sweep),
        onPressed: () {
          ref.read(cacheSizeProvider.notifier).clearCache();
        },
      ),
    );
  }
}
