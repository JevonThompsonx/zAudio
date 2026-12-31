import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:zaudio/app/config/constants.dart';
import 'package:zaudio/app/init.dart';
import 'package:zaudio/app/models/server.dart';
import 'package:zaudio/app/providers/settings_provider.dart';
import 'package:zaudio/features/auth/ui/add_server_sheet.dart';
import 'package:zaudio/features/auth/ui/add_user_sheet.dart';
import 'package:zaudio/features/auth/ui/user_tile.dart';
import 'package:zaudio/shared/helpers/extensions.dart';
import 'package:zaudio/shared/widgets/app_buttons.dart';
import 'package:zaudio/shared/widgets/app_dialog.dart';
import 'package:zaudio/shared/widgets/waveform.dart';
import 'package:zaudio/storage/local/servers_store.dart';
import 'package:zaudio/storage/local/users_store.dart';

class ServerTile extends ConsumerStatefulWidget {
  const new(this.server, {super.key});

  final Server server;

  @override
  ConsumerState<ServerTile> createState() => _ServerTileState();
}

class _ServerTileState extends ConsumerState<ServerTile> {
  bool _expanded = false;

  @override
  Widget build(BuildContext context) {
    final usersAsync = ref.watch(usersOfServerProvider(widget.server.url));
    final color = widget.server.url.color;

    return Column(
      children: [
        InkWell(
          borderRadius: .circular(kRadius),
          onTap: () => setState(() => _expanded = !_expanded),
          onLongPress: () {
            Clipboard.setData(
              ClipboardData(text: widget.server.url.toString()),
            );
            ScaffoldMessenger.of(context).showSnackBar(
              SnackBar(
                content: Text(l10n.copiedToClipboard),
                duration: const Duration(seconds: 1),
              ),
            );
          },
          child: Padding(
            padding: const .all(16),
            child: Row(
              children: [
                Container(width: 4, height: 24, color: color),
                const SizedBox(width: 12),
                Expanded(
                  child: Text(
                    widget.server.url.cleanString,
                    style: Theme.of(context).textTheme.bodyLarge,
                  ),
                ),
                if (usersAsync.hasValue)
                  Padding(
                    padding: const .symmetric(horizontal: 8),
                    child: Text(
                      '${usersAsync.value?.length}',
                      style: Theme.of(context).textTheme.labelSmall,
                    ),
                  ),
                AnimatedContainer(
                  duration: kDurationSm,
                  child: Icon(
                    _expanded ? Icons.unfold_less : Icons.unfold_more,
                  ),
                ),
              ],
            ),
          ),
        ),
        usersAsync.when(
          loading: () => const Center(child: RandomWaveform()),
          error: (e, _) => Center(
            child: Padding(
              padding: const .all(16),
              child: Text('${l10n.errorLoadingUsers}: $e'),
            ),
          ),
          data: (users) => Column(
            children: [
              ...users.map(
                (user) => UserTile(user: user, server: widget.server),
              ),
              AnimatedSize(
                duration: kDurationSm,
                curve: Curves.easeInOut,
                child: !_expanded
                    ? const SizedBox.shrink()
                    : Padding(
                        padding: const .only(left: 16, right: 16, bottom: 16),
                        child: Column(
                          children: [
                            SizedBox(
                              width: double.infinity,
                              child: AppOutlinedButton(
                                icon: const Icon(Icons.delete_forever),
                                text: l10n.deleteServer,
                                isDestructive: true,
                                onPressed: () {
                                  AppDialog.show(
                                    context,
                                    title: l10n.deleteServerQ,
                                    body: Text(
                                      '${widget.server.url.cleanString}\n\n'
                                      '${users.isEmpty ? l10n.noUsersServer : '${l10n.followingUsers}\n'
                                                '${users.map((e) => '$kDot ${e.username}').join('\n')}'}',
                                      style: Theme.of(context)
                                          .textTheme
                                          .bodyLarge,
                                    ),
                                    isDestructive: true,
                                    actionLabel: l10n.delete,
                                    onTap: () async {
                                      final users = await ref
                                          .read(usersStoreProvider)
                                          .removeUsersByServer(
                                            widget.server.url,
                                          );
                                      await ref
                                          .read(appSettingsProvider.notifier)
                                          .deleteSettings(users);
                                      await ref
                                          .read(serversStoreProvider)
                                          .remove(widget.server.id);
                                    },
                                  );
                                },
                              ),
                            ),
                            const SizedBox(height: 8),
                            SizedBox(
                              width: double.infinity,
                              child: AppOutlinedButton(
                                icon: const Icon(Icons.edit),
                                text: l10n.edit,
                                onPressed: () {
                                  showAddServerSheet(context, widget.server);
                                },
                              ),
                            ),
                            const SizedBox(height: 8),
                            SizedBox(
                              width: double.infinity,
                              child: AppFilledButton(
                                icon: const Icon(Icons.add),
                                text: l10n.addUser,
                                onPressed: () {
                                  showAddUserSheet(context, widget.server.url);
                                },
                              ),
                            ),
                          ],
                        ),
                      ),
              ),
            ],
          ),
        ),
      ],
    );
  }
}
