import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:zaudio/api/abs/abs_api.dart';
import 'package:zaudio/app/config/keys.dart';
import 'package:zaudio/app/init.dart';
import 'package:zaudio/app/providers/authenticated_user_provider.dart';
import 'package:zaudio/app/providers/repository_providers.dart';
import 'package:zaudio/app/repositories/item_repository.dart';
import 'package:zaudio/features/manage/logic/refresh_library.dart';
import 'package:zaudio/shared/helpers/abs_model_extensions.dart';
import 'package:zaudio/shared/helpers/extensions.dart';
import 'package:zaudio/shared/helpers/helpers.dart';

/// Shows exactly what goes before an item is removed from the server.
/// Returns true when the item was removed.
Future<bool> showDeleteItemDialog(
  BuildContext context,
  WidgetRef ref,
  String itemId,
) async {
  final container = ProviderScope.containerOf(context, listen: false);
  final ItemRepository repository;
  final LibraryItem item;
  try {
    final user = await ref.read(authenticatedUserProvider.future);
    repository = ref.read(itemRepositoryProvider(user));
    item = await repository.getItem(itemId);
  } catch (_) {
    globalMessengerKey.currentState?.showAppSnackBar(
      l10n.removeItemFailed,
      isError: true,
    );
    return false;
  }
  if (!context.mounted) return false;

  final deleteFiles = await showDialog<bool>(
    context: context,
    builder: (_) => _DeleteItemDialog(item),
  );
  if (deleteFiles == null) return false;

  try {
    await repository.deleteItem(itemId, deleteFiles: deleteFiles);
  } catch (_) {
    globalMessengerKey.currentState?.showAppSnackBar(
      l10n.removeItemFailed,
      isError: true,
    );
    return false;
  }
  refreshLibraryLists(container);
  globalMessengerKey.currentState?.showAppSnackBar(l10n.success);
  return true;
}

class _DeleteItemDialog extends StatefulWidget {
  const new(this.item);

  final LibraryItem item;

  @override
  State<_DeleteItemDialog> createState() => _DeleteItemDialogState();
}

class _DeleteItemDialogState extends State<_DeleteItemDialog> {
  var _deleteFiles = false;

  @override
  Widget build(BuildContext context) {
    final item = widget.item;
    final scheme = Theme.of(context).colorScheme;
    return AlertDialog(
      title: Text(l10n.removeFromServer),
      content: SingleChildScrollView(
        child: Column(
          mainAxisSize: .min,
          crossAxisAlignment: .start,
          children: [
            Text(
              item.title ?? item.relPath,
              style: Theme.of(context).textTheme.titleMedium,
            ),
            const SizedBox(height: 8),
            Text(item.relPath),
            Text(formatBytes(item.size)),
            const SizedBox(height: 8),
            CheckboxListTile(
              contentPadding: .zero,
              controlAffinity: .leading,
              value: _deleteFiles,
              onChanged: (value) =>
                  setState(() => _deleteFiles = value ?? false),
              title: Text(l10n.alsoDeleteFiles),
              subtitle: Text(
                _deleteFiles ? l10n.deleteFilesWarning : l10n.keepFilesNote,
              ),
            ),
          ],
        ),
      ),
      actions: [
        TextButton(
          onPressed: () => Navigator.of(context).pop(),
          child: Text(l10n.cancel),
        ),
        FilledButton(
          style: FilledButton.styleFrom(
            backgroundColor: scheme.error,
            foregroundColor: scheme.onError,
          ),
          onPressed: () => Navigator.of(context).pop(_deleteFiles),
          child: Text(_deleteFiles ? l10n.deleteFilesAction : l10n.remove),
        ),
      ],
    );
  }
}
