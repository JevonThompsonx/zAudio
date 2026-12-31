import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:zaudio/app/config/glass.dart';
import 'package:zaudio/app/providers/nav_providers.dart';
import 'package:zaudio/app/providers/settings_provider.dart';

class NavBar extends ConsumerWidget {
  const new({
    required this.currentIndex,
    required this.onTap,
    this.onSameIndexTap,
    super.key,
  });

  Widget _glassed(bool liquidGlass, Widget bar) =>
      liquidGlass ? GlassBlur(child: bar) : bar;

  final int currentIndex;
  final void Function(int) onTap;
  final void Function(int)? onSameIndexTap;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final targets = ref.watch(effectiveNavTargetsProvider);
    final liquidGlass = ref.watch(liquidGlassProvider);
    final labelBehavior = ref.watch(navLabelBehaviorProvider);

    return MediaQuery.removePadding(
      context: context,
      removeBottom: true,
      child: _glassed(
        liquidGlass,
        NavigationBar(
          selectedIndex: currentIndex,
          labelBehavior: labelBehavior,
          onDestinationSelected: (index) {
            if (index == currentIndex) {
              onSameIndexTap?.call(index);
              return;
            }
            onTap(index);
          },
          destinations: [
            for (final target in targets)
              NavigationDestination(
                icon: Icon(target.item.icon),
                label: target.label,
                tooltip: target.label,
                selectedIcon: Icon(target.item.selectedIcon),
              ),
          ],
        ),
      ),
    );
  }
}
