import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';
import 'package:zaudio/app/config/constants.dart';
import 'package:zaudio/app/init.dart';
import 'package:zaudio/app/logs/log_service.dart';
import 'package:zaudio/app/models/server.dart';
import 'package:zaudio/app/models/user.dart';
import 'package:zaudio/app/providers/api_providers.dart';
import 'package:zaudio/app/providers/nav_providers.dart';
import 'package:zaudio/app/providers/settings_provider.dart';
import 'package:zaudio/features/auth/logic/user_auth_status.dart';
import 'package:zaudio/features/auth/ui/add_user_sheet.dart';
import 'package:zaudio/shared/helpers/extensions.dart';
import 'package:zaudio/shared/widgets/app_dialog.dart';
import 'package:zaudio/storage/local/users_store.dart';

class UserTile extends ConsumerWidget {
  const new({super.key, required this.user, required this.server});

  final UserDomain user;
  final Server server;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final scheme = Theme.of(context).colorScheme;
    final textTheme = Theme.of(context).textTheme;
    final color = server.url.color;
    final authStatus = ref.watch(userAuthStatusProvider(user.id)).value;
    final loginNeeded = authStatus == .loginRequired;
    final isActive = authStatus == .active;

    return InkWell(
      borderRadius: .circular(kRadius),
      onTap: () async {
        if (isActive) {
          final previous = ref.read(currentUserProvider);
          if (previous?.id == user.id) return;
          LogService.log(l10n.switchingToUser(user.username), level: .info);
          await ref.read(appSettingsProvider.notifier).setCurrentUser(user);
          await ref
              .read(appSettingsProvider.notifier)
              .setServerUrl(user.serverUrl);
          if (previous != null) {
            ref
              ..invalidate(apiClientProvider(previous))
              ..invalidate(socketApiProvider(previous));
          }
          if (context.mounted) {
            context.go(ref.read(startupRouteProvider));
          }
        } else if (loginNeeded) {
          await showAddUserSheet(context, server.url, user.username);
        }
      },
      child: Padding(
        padding: const .all(16),
        child: Row(
          children: [
            Container(width: 4, height: 24, color: color),
            const SizedBox(width: 16),
            Expanded(
              child: RichText(
                text: TextSpan(
                  text: user.username,
                  style: textTheme.bodyLarge?.copyWith(color: scheme.onSurface),
                  children: [
                    TextSpan(
                      text: '  (${user.userType})',
                      style: textTheme.labelSmall?.copyWith(
                        color: scheme.onSurface,
                      ),
                    ),
                  ],
                ),
              ),
            ),
            const SizedBox(width: 8),
            Text(
              loginNeeded
                  ? l10n.noSession
                  : isActive
                  ? l10n.active
                  : '${l10n.loading}...',
              style: textTheme.labelSmall?.copyWith(
                color: scheme.onSurface,
                fontStyle: FontStyle.italic,
              ),
            ),
            const SizedBox(width: 8),
            InkWell(
              borderRadius: .circular(48),
              onTap: () {
                AppDialog.show(
                  context,
                  title: l10n.deleteUserQ(user.username),
                  isDestructive: true,
                  actionLabel: l10n.delete,
                  onTap: () async {
                    await ref.read(usersStoreProvider).delete(user.id);
                  },
                );
              },
              child: Icon(Icons.delete_outline, color: scheme.error),
            ),
          ],
        ),
      ),
    );
  }
}
