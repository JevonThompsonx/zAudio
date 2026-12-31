import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';
import 'package:zaudio/api/abs/abs_api.dart';
import 'package:zaudio/app/config/keys.dart';
import 'package:zaudio/app/config/router.dart';
import 'package:zaudio/app/init.dart';
import 'package:zaudio/app/models/storage_location.dart';
import 'package:zaudio/app/providers/authenticated_user_provider.dart';
import 'package:zaudio/app/providers/media_progress_map_provider.dart';
import 'package:zaudio/app/providers/repository_providers.dart';
import 'package:zaudio/app/providers/settings_provider.dart';
import 'package:zaudio/app/providers/user_provider.dart';
import 'package:zaudio/features/ai/ui/recap_dialog.dart';
import 'package:zaudio/features/downloads/logic/download_queue.dart';
import 'package:zaudio/features/downloads/logic/downloads_provider.dart';
import 'package:zaudio/features/downloads/logic/storage_locations_provider.dart';
import 'package:zaudio/features/downloads/ui/download_button.dart';
import 'package:zaudio/features/item/logic/user_progress_actions.dart';
import 'package:zaudio/features/manage/ui/delete_item_dialog.dart';
import 'package:zaudio/features/player/logic/queue_providers.dart';
import 'package:zaudio/features/widget/logic/widget_controller.dart';
import 'package:zaudio/shared/helpers/abs_model_extensions.dart';
import 'package:zaudio/shared/helpers/extensions.dart';
import 'package:zaudio/shared/widgets/app_bottom_sheet.dart';
import 'package:zaudio/storage/local/auto_delete_exclusion_store.dart';

Future<void> showMoreItemOptionsSheet(
  BuildContext context, {
  required String itemId,
  String? episodeId,
  bool inDetailScreen = false,
  bool fromContinueListening = false,
  bool fromContinueSeries = false,
  String? seriesId,
}) => AppBottomSheet.show(
  context,
  title: l10n.more,
  body: _MoreOptionsWidget(
    itemId: itemId,
    episodeId: episodeId,
    inDetailScreen: inDetailScreen,
    fromContinueListening: fromContinueListening,
    fromContinueSeries: fromContinueSeries,
    seriesId: seriesId,
  ),
);

typedef _Option = ({
  String title,
  IconData icon,
  Future<void> Function() onTap,
});

class _MoreOptionsWidget extends ConsumerStatefulWidget {
  const new({
    required this.itemId,
    this.episodeId,
    required this.inDetailScreen,
    required this.fromContinueListening,
    required this.fromContinueSeries,
    this.seriesId,
  });

  final String itemId;
  final String? episodeId;
  final bool inDetailScreen;
  final bool fromContinueListening;
  final bool fromContinueSeries;
  final String? seriesId;

  @override
  ConsumerState<_MoreOptionsWidget> createState() => _MoreOptionsWidgetState();
}

class _MoreOptionsWidgetState extends ConsumerState<_MoreOptionsWidget> {
  var _isBusy = false;

  Future<void> _runWithLoading(
    Future<bool> Function() action,
    String success,
    String failure,
  ) async {
    if (_isBusy) return;
    setState(() => _isBusy = true);
    final successResult = await action();
    if (!mounted) return;
    setState(() => _isBusy = false);
    globalMessengerKey.currentState?.hideCurrentSnackBar();
    globalMessengerKey.currentState?.showAppSnackBar(
      successResult ? success : failure,
      isError: !successResult,
    );
  }

  @override
  Widget build(BuildContext context) {
    final isAdmin = ref.watch(isUserAdminProvider);
    final hasUser = ref.watch(currentUserProvider) != null;
    final mediaProgress = ref
        .watch(mediaProgressFromMapProvider(widget.itemId, widget.episodeId))
        .value;
    final canDownload =
        ref.watch(userPermissionsProvider).value?.download ?? false;
    final canDelete = ref.watch(canUserDeleteProvider).value ?? false;

    final heard = mediaProgress?.currentTime;
    final options = <_Option>[
      if (widget.episodeId == null && heard != null && heard > Duration.zero)
        (
          title: l10n.whereWasI,
          icon: Icons.history_edu_outlined,
          onTap: () => showRecapDialog(context, widget.itemId, heard),
        ),
      (
        title: l10n.addToQueue,
        icon: Icons.horizontal_split_outlined,
        onTap: () async {
          if (_isBusy) return;
          setState(() => _isBusy = true);
          await ref
              .read(queueProvider.notifier)
              .addToQueue(itemId: widget.itemId, episodeId: widget.episodeId);
          if (!mounted) return;
          setState(() => _isBusy = false);
          globalMessengerKey.currentState?.showAppSnackBar(l10n.addedToQueue);
        },
      ),
    ];

    if (hasUser &&
        mediaProgress != null &&
        mediaProgress.isFinished == true &&
        !widget.inDetailScreen) {
      options.add((
        title: l10n.removeProgress,
        icon: Icons.delete_outline,
        onTap: () => _runWithLoading(
          () async {
            final actions = await ref.read(userProgressActionsProvider.future);
            return actions.remove(mediaProgress.id);
          },
          l10n.progressRemoved,
          l10n.progressRemoveFailed,
        ),
      ));
    }

    if (hasUser &&
        mediaProgress?.isFinished != true &&
        !widget.inDetailScreen) {
      options.add((
        title: l10n.markAsComplete,
        icon: Icons.beenhere_outlined,
        onTap: () => _runWithLoading(
          () async {
            final actions = await ref.read(userProgressActionsProvider.future);
            return actions.markComplete(
              itemId: widget.itemId,
              episodeId: widget.episodeId,
            );
          },
          l10n.progressMarkedComplete,
          l10n.progressMarkCompleteFailed,
        ),
      ));
    }

    if (hasUser && widget.fromContinueListening && mediaProgress != null) {
      options.add((
        title: l10n.removeFromContinueListening,
        icon: Icons.playlist_remove,
        onTap: () => _runWithLoading(
          () async {
            final actions = await ref.read(userProgressActionsProvider.future);
            return actions.removeFromContinueListening(mediaProgress.id);
          },
          l10n.removedFromContinueListening,
          l10n.removeFromContinueListeningFailed,
        ),
      ));
    }

    if (hasUser && widget.fromContinueSeries && widget.seriesId != null) {
      options.add((
        title: l10n.removeSeriesFromContinueListening,
        icon: Icons.playlist_remove,
        onTap: () => _runWithLoading(
          () async {
            final actions = await ref.read(userProgressActionsProvider.future);
            return actions.removeSeriesFromContinueListening(widget.seriesId!);
          },
          l10n.seriesRemovedFromContinueListening,
          l10n.removeSeriesFromContinueListeningFailed,
        ),
      ));
    }

    final downloaded = ref.watch(
      downloadItemProvider(widget.itemId, widget.episodeId),
    );
    if (downloaded != null) {
      final downloadKey = mediaItemIdKey(widget.itemId, widget.episodeId);
      final excluded = ref.watch(autoDeleteExclusionsProvider).value ?? {};
      if (excluded.contains(downloadKey)) {
        options.add((
          title: l10n.includeInAutoDelete,
          icon: Icons.autorenew,
          onTap: () async {
            if (_isBusy) return;
            setState(() => _isBusy = true);
            await ref
                .read(autoDeleteExclusionStoreProvider)
                .remove(downloadKey);
            if (!mounted) return;
            setState(() => _isBusy = false);
            globalMessengerKey.currentState?.showAppSnackBar(l10n.success);
          },
        ));
      }
      options.add((
        title: l10n.removeDownloadQ,
        icon: Icons.delete_outline,
        onTap: () async {
          if (_isBusy) return;
          setState(() => _isBusy = true);
          await ref
              .read(downloadQueueProvider.notifier)
              .delete(widget.itemId, widget.episodeId);
          if (!mounted) return;
          setState(() => _isBusy = false);
        },
      ));
    } else if (canDownload) {
      options.add((
        icon: Icons.file_download_outlined,
        title: l10n.download,
        onTap: () async {
          if (_isBusy) return;
          final MediaType type = widget.episodeId != null ? .podcast : .book;
          final queue = ref.read(downloadQueueProvider.notifier);
          final defaultLocation = ref.read(
            preferredDownloadLocationProvider(type),
          );
          final location =
              defaultLocation ??
              await showDialog<StorageLocation?>(
                context: context,
                builder: (_) => ChooseLocationDialog(type),
              );
          if (location != null) {
            setState(() => _isBusy = true);
            await queue.enqueue(
              libraryItemId: widget.itemId,
              episodeId: widget.episodeId,
              location: location,
            );
            if (!mounted) return;
            setState(() => _isBusy = false);
          }
        },
      ));
    }

    if (isAdmin) {
      options
        ..add((
          title: l10n.reScan,
          icon: Icons.refresh,
          onTap: () async {
            if (_isBusy) return;
            setState(() => _isBusy = true);
            final user = await ref.watch(authenticatedUserProvider.future);
            final result = await ref
                .read(itemRepositoryProvider(user))
                .scanItem(widget.itemId);
            if (!mounted) return;
            setState(() => _isBusy = false);
            globalMessengerKey.currentState?.hideCurrentSnackBar();
            if (result != null) {
              globalMessengerKey.currentState?.showAppSnackBar(result.label);
            }
          },
        ))
        ..add((
          title: l10n.editMetadata,
          icon: Icons.edit,
          onTap: () async {
            Navigator.of(context).pop();
            if (context.mounted) {
              await context.push(AppRoute.editMetadata.withId(widget.itemId));
            }
          },
        ));
    }

    if (canDelete && widget.episodeId == null) {
      options.add((
        title: l10n.removeFromServer,
        icon: Icons.delete_forever_outlined,
        onTap: () async {
          if (_isBusy) return;
          final router = GoRouter.of(context);
          final removed = await showDeleteItemDialog(
            context,
            ref,
            widget.itemId,
          );
          // The sheet closes itself after this. The detail page of a removed
          // item has nothing left to show, so it goes right after the sheet.
          if (removed && widget.inDetailScreen) {
            WidgetsBinding.instance.addPostFrameCallback((_) {
              if (router.canPop()) router.pop();
            });
          }
        },
      ));
    }

    options.add((
      title: l10n.copyPlayLink,
      icon: Icons.bolt,
      onTap: () async {
        if (_isBusy) return;
        setState(() => _isBusy = true);
        final link = 'zaudio://play?id=${widget.itemId}';
        await Clipboard.setData(ClipboardData(text: link));
        if (!mounted) return;
        setState(() => _isBusy = false);
        if (context.mounted) {
          ScaffoldMessenger.of(context).showAppSnackBar(l10n.copiedToClipboard);
        }
      },
    ));

    if (ref.read(widgetControllerProvider.notifier).isActive) {
      options.add((
        title: l10n.bindToWidget,
        icon: Icons.widgets_outlined,
        onTap: () async {
          if (_isBusy) return;
          setState(() => _isBusy = true);
          final success = await ref
              .read(widgetControllerProvider.notifier)
              .bindActiveWidget(
                itemId: widget.itemId,
                episodeId: widget.episodeId,
              );
          if (!mounted) return;
          setState(() => _isBusy = false);
          globalMessengerKey.currentState?.showAppSnackBar(
            success ? l10n.success : l10n.failed,
            isError: !success,
          );
        },
      ));
    }

    return Column(
      children: [
        if (_isBusy)
          const Padding(
            padding: .only(bottom: 8),
            child: LinearProgressIndicator(),
          ),
        ...options.map(
          (e) => ListTile(
            title: Text(e.title),
            leading: Icon(e.icon),
            enabled: !_isBusy,
            onTap: _isBusy
                ? null
                : () async {
                    await e.onTap.call();
                    if (context.mounted) {
                      Navigator.of(context).pop();
                    }
                  },
          ),
        ),
      ],
    );
  }
}
