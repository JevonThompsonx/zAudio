import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';
import 'package:zaudio/app/config/router.dart';
import 'package:zaudio/app/init.dart';
import 'package:zaudio/app/providers/settings_provider.dart';
import 'package:zaudio/features/auth/logic/user_session_controller.dart';
import 'package:zaudio/features/settings/logic/settings_index.dart';
import 'package:zaudio/features/settings/ui/settings_flash_tile.dart';
import 'package:zaudio/features/settings/ui/settings_header.dart';
import 'package:zaudio/shared/widgets/app_dialog.dart';
import 'package:zaudio/shared/widgets/waveform.dart';

class AccountSection extends ConsumerStatefulWidget {
  final SettingId? targetId;

  const new({super.key, this.targetId});

  @override
  ConsumerState<AccountSection> createState() => _AccountSectionState();
}

class _AccountSectionState extends ConsumerState<AccountSection> {
  final _targetKey = GlobalKey();

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) return;
      scrollToTarget(_targetKey);
    });
  }

  @override
  Widget build(BuildContext context) {
    final user = ref.watch(currentUserProvider);
    final sessionState = ref.watch(userSessionControllerProvider);
    final isLoggingOut = sessionState == .loading;

    return Column(
      crossAxisAlignment: .start,
      children: [
        SettingsHeader(
          title: user?.username ?? l10n.username,
          children: [
            FlashTile(
              isTarget: widget.targetId == .accountSwitchAccount,
              targetKey: _targetKey,
              child: ListTile(
                leading: const Icon(Icons.switch_account),
                title: Text(l10n.switchAccount),
                onTap: () async {
                  final confirmed = await AppDialog.show<bool>(
                    context,
                    title: l10n.switchAccount,
                    body: Text(l10n.switchAccountConfirm),
                    actionLabel: l10n.switchAccount,
                    onTap: () async {},
                  );
                  if (confirmed == true) {
                    await ref
                        .read(userSessionControllerProvider.notifier)
                        .switchUser();
                    if (context.mounted) {
                      context.go(AppRoute.login.path);
                    }
                  }
                },
              ),
            ),
            FlashTile(
              isTarget: widget.targetId == .accountLogout,
              targetKey: _targetKey,
              child: ListTile(
                leading: const Icon(Icons.logout),
                title: isLoggingOut
                    ? const RandomWaveform()
                    : Text(l10n.logout),
                onTap: user == null || isLoggingOut
                    ? null
                    : () async {
                        final confirmed = await AppDialog.show<bool>(
                          context,
                          title: l10n.logout,
                          body: Text(l10n.logoutConfirm),
                          actionLabel: l10n.logout,
                          isDestructive: true,
                          onTap: () async {},
                        );
                        if (confirmed == true) {
                          await ref
                              .read(userSessionControllerProvider.notifier)
                              .logout(user);
                          if (context.mounted) {
                            context.go(AppRoute.login.path);
                          }
                        }
                      },
              ),
            ),
          ],
        ),
      ],
    );
  }
}
