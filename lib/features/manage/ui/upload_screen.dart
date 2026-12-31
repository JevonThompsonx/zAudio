import 'package:file_picker/file_picker.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:path/path.dart' as p;
import 'package:zaudio/api/abs/abs_api.dart';
import 'package:zaudio/app/init.dart';
import 'package:zaudio/app/providers/api_providers.dart';
import 'package:zaudio/app/providers/authenticated_user_provider.dart';
import 'package:zaudio/app/providers/user_provider.dart';
import 'package:zaudio/features/ai/logic/cleanup.dart';
import 'package:zaudio/features/ai/logic/tiers.dart';
import 'package:zaudio/features/library/logic/user_libraries_provider.dart';
import 'package:zaudio/features/manage/logic/refresh_library.dart';
import 'package:zaudio/shared/helpers/extensions.dart';
import 'package:zaudio/shared/widgets/error_retry.dart';

class UploadScreen extends ConsumerStatefulWidget {
  const new({super.key});

  @override
  ConsumerState<UploadScreen> createState() => _UploadScreenState();
}

class _UploadScreenState extends ConsumerState<UploadScreen> {
  final _title = TextEditingController();
  final _author = TextEditingController();
  final _series = TextEditingController();
  String? _libraryId;
  String? _folderId;
  var _files = <PlatformFile>[];
  double? _progress;

  /// The title that came from a file name and not from the owner.
  String? _guess;

  @override
  void dispose() {
    _title.dispose();
    _author.dispose();
    _series.dispose();
    super.dispose();
  }

  Future<void> _pick() async {
    final picked = await FilePicker.pickFiles();
    if (!mounted || picked.isEmpty) return;
    setState(() {
      _files = picked.where((f) => f.path != null).toList();
      // A guess from the file name saves typing and can be changed.
      final typed = _title.text.trim();
      if ((typed.isEmpty || typed == _guess) && _files.isNotEmpty) {
        final name = p.basenameWithoutExtension(_files.first.name);
        _title.text = _guess = tidyTitle(name) ?? name;
      }
    });
  }

  Future<void> _upload(Library library, Folder folder) async {
    final container = ProviderScope.containerOf(context, listen: false);
    final messenger = ScaffoldMessenger.of(context);
    final isAdmin = ref.read(isUserAdminProvider);
    setState(() => _progress = 0);
    try {
      final user = await ref.read(authenticatedUserProvider.future);
      // Read before the upload: the screen may be gone when it ends.
      final api = ref.read(libraryApiProvider(user));
      await api.upload(
        libraryId: library.id,
        folderId: folder.id,
        title: _title.text.trim(),
        author: _author.text.trim(),
        series: _series.text.trim(),
        files: [
          for (final file in _files)
            FileUpload.fromPath(filename: file.name, filePath: file.path!),
        ],
        onProgress: (sent, total) {
          if (mounted && total > 0) {
            setState(() => _progress = sent / total);
          }
        },
      );
      // Only an admin may scan. A server that watches its folders finds the
      // files by itself.
      if (isAdmin) {
        try {
          await api.scan(library.id);
        } catch (_) {
          // The files arrived; a later scan lists them.
        }
      }
      refreshLibraryLists(container);
      messenger.showAppSnackBar(l10n.uploadDone);
      if (mounted) setState(() => _files = []);
    } catch (e) {
      final reason = switch (e) {
        ApiException(:final statusCode?) when statusCode > 0 =>
          'HTTP $statusCode',
        ApiException(:final message) => message,
        AiException(:final message) => message,
        _ => '$e',
      };
      messenger.showAppSnackBar('${l10n.uploadFailed}: $reason', isError: true);
    } finally {
      if (mounted) setState(() => _progress = null);
    }
  }

  @override
  Widget build(BuildContext context) {
    final libraries = ref.watch(userLibrariesProvider);
    return Scaffold(
      appBar: AppBar(title: Text(l10n.uploadBook)),
      body: libraries.when(
        loading: () => const Center(child: CircularProgressIndicator()),
        error: (_, _) => ErrorRetryWidget(
          l10n.failed,
          onRetry: () => ref.invalidate(userLibrariesProvider),
        ),
        data: _form,
      ),
    );
  }

  Widget _form(List<Library> libraries) {
    final library =
        libraries.firstWhereOrNull((l) => l.id == _libraryId) ??
        libraries.firstOrNull;
    final folder =
        library?.folders.firstWhereOrNull((f) => f.id == _folderId) ??
        library?.folders.firstOrNull;
    final busy = _progress != null;
    final ready =
        !busy &&
        folder != null &&
        _files.isNotEmpty &&
        _title.text.trim().isNotEmpty;

    return ListView(
      padding: const .all(16),
      children: [
        DropdownMenu<String>(
          key: ValueKey('library-${library?.id}'),
          expandedInsets: .zero,
          enabled: !busy,
          label: Text(l10n.library),
          initialSelection: library?.id,
          onSelected: (id) => setState(() {
            _libraryId = id;
            _folderId = null;
          }),
          dropdownMenuEntries: [
            for (final l in libraries)
              DropdownMenuEntry(value: l.id, label: l.name),
          ],
        ),
        if (library != null && library.folders.length > 1) ...[
          const SizedBox(height: 12),
          DropdownMenu<String>(
            key: ValueKey('folder-${folder?.id}'),
            expandedInsets: .zero,
            enabled: !busy,
            label: Text(l10n.folder),
            initialSelection: folder?.id,
            onSelected: (id) => setState(() => _folderId = id),
            dropdownMenuEntries: [
              for (final f in library.folders)
                DropdownMenuEntry(value: f.id, label: f.fullPath),
            ],
          ),
        ],
        for (final (controller, label) in [
          (_title, l10n.title),
          (_author, l10n.author),
          (_series, l10n.series),
        ]) ...[
          const SizedBox(height: 12),
          TextField(
            controller: controller,
            enabled: !busy,
            decoration: InputDecoration(labelText: label),
            onChanged: (_) => setState(() {}),
          ),
        ],
        const SizedBox(height: 12),
        OutlinedButton.icon(
          onPressed: busy ? null : _pick,
          icon: const Icon(Icons.attach_file),
          label: Text(l10n.chooseFiles),
        ),
        for (final file in _files)
          ListTile(
            dense: true,
            title: Text(file.name),
            trailing: IconButton(
              tooltip: l10n.remove,
              icon: const Icon(Icons.close),
              onPressed: busy
                  ? null
                  : () => setState(() => _files = [..._files]..remove(file)),
            ),
          ),
        const SizedBox(height: 12),
        if (busy) LinearProgressIndicator(value: _progress),
        const SizedBox(height: 12),
        FilledButton(
          onPressed: ready ? () => _upload(library!, folder) : null,
          child: Text(l10n.upload),
        ),
      ],
    );
  }
}
