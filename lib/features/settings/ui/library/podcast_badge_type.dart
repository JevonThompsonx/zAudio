import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:zaudio/app/init.dart';
import 'package:zaudio/app/models/enums.dart';
import 'package:zaudio/app/providers/settings_provider.dart';
import 'package:zaudio/shared/widgets/app_bottom_sheet.dart';

class PodcastBadgeTypeTile extends ConsumerWidget {
  const new({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final type = ref.watch(podcastBadgeTypeProvider);
    return ListTile(
      leading: const Icon(Icons.label),
      trailing: const Icon(Icons.chevron_right),
      title: Text(l10n.podcastBadgeType),
      subtitle: Text(type.label),
      onTap: () {
        AppBottomSheet.show(
          context,
          title: l10n.podcastBadgeType,
          body: Consumer(
            builder: (context, ref, _) {
              final current = ref.watch(podcastBadgeTypeProvider);
              return RadioGroup(
                groupValue: current,
                onChanged: (target) {
                  if (target != null) {
                    ref
                        .read(userSettingsProvider.notifier)
                        .setPodcastBadgeType(target);
                  }
                },
                child: Column(
                  children: [
                    ...PodcastBadgeType.values.map(
                      (t) => RadioListTile(value: t, title: Text(t.label)),
                    ),
                  ],
                ),
              );
            },
          ),
        );
      },
    );
  }
}
