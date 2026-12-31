import 'dart:async';
import 'dart:typed_data';

import 'package:dio/dio.dart' show ProgressCallback;
import 'package:file_picker/file_picker.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:zaudio/api/abs/abs_api.dart' hide FileType;
import 'package:zaudio/app/init.dart';
import 'package:zaudio/app/models/user.dart';
import 'package:zaudio/app/providers/api_providers.dart';
import 'package:zaudio/app/providers/authenticated_user_provider.dart';
import 'package:zaudio/app/providers/user_provider.dart';
import 'package:zaudio/features/library/logic/user_libraries_provider.dart';
import 'package:zaudio/features/manage/ui/upload_screen.dart';

import '../../../helpers/init_globals.dart';

final _user = UserDomain(
  id: 'u',
  username: 'u',
  userType: 'user',
  serverUrl: Uri.parse('http://localhost'),
);

final _library = Library(
  id: 'lib-1',
  name: 'Books',
  folders: [
    Folder(
      id: 'fol-1',
      fullPath: '/books',
      libraryId: 'lib-1',
      addedAt: DateTime(2026),
    ),
  ],
  displayOrder: 1,
  mediaType: .book,
  createdAt: DateTime(2026),
  lastUpdate: DateTime(2026),
);

class _FailingLibraryApi extends LibraryApi {
  new() : super(ApiClient(baseUrl: Uri.parse('http://localhost')));

  @override
  Future<void> upload({
    required String libraryId,
    required String folderId,
    required String title,
    required List<FileUpload> files,
    String? author,
    String? series,
    ProgressCallback? onProgress,
  }) async => throw const ApiException('No space left on the server');
}

final class _PickedFile extends PlatformFile {
  new(this.name);

  @override
  final String name;

  @override
  Uri get uri => Uri.file('/tmp/$name');

  @override
  get xFile => throw UnimplementedError();

  @override
  int? lengthSync() => 1;

  @override
  Future<int?> length() async => 1;

  @override
  Future<Uint8List> readAsBytes() async => Uint8List(0);

  @override
  Stream<Uint8List> readAsByteStream() => const Stream.empty();
}

final class _PickedFiles extends FilePickerPlatform {
  new(this.files);

  final List<PlatformFile> files;

  @override
  Future<List<PlatformFile>> pickFiles({
    String? dialogTitle,
    String? initialDirectory,
    FileType type = FileType.any,
    List<String>? allowedExtensions,
    Function(FilePickerStatus)? onFileLoading,
    int compressionQuality = 0,
    AndroidOptions androidOptions = const AndroidOptions(),
    DarwinOptions darwinOptions = const DarwinOptions(),
    WindowsOptions windowsOptions = const WindowsOptions(),
    LinuxOptions linuxOptions = const LinuxOptions(),
    WebOptions webOptions = const WebOptions(),
  }) async => files;
}

void main() {
  setUpAll(initGlobals);
  tearDownAll(disposeGlobals);

  testWidgets('an upload says why it failed', (tester) async {
    final previous = FilePickerPlatform.instance;
    FilePickerPlatform.instance = _PickedFiles([_PickedFile('01.mp3')]);
    addTearDown(() => FilePickerPlatform.instance = previous);

    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          authenticatedUserProvider.overrideWith((ref) async => _user),
          userLibrariesProvider.overrideWith((ref) async => [_library]),
          isUserAdminProvider.overrideWithValue(false),
          libraryApiProvider.overrideWith((ref, user) => _FailingLibraryApi()),
        ],
        child: const MaterialApp(home: UploadScreen()),
      ),
    );
    await tester.pumpAndSettle();
    await tester.tap(find.text(l10n.chooseFiles));
    await tester.pumpAndSettle();
    await tester.tap(find.text(l10n.upload));
    await tester.pumpAndSettle();

    expect(
      find.text('${l10n.uploadFailed}: No space left on the server'),
      findsOneWidget,
    );
    expect(tester.takeException(), isNull);
  });
}
