import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:zaudio/api/abs/abs_api.dart';
import 'package:zaudio/app/config/keys.dart';
import 'package:zaudio/app/init.dart';
import 'package:zaudio/app/models/user.dart';
import 'package:zaudio/app/providers/authenticated_user_provider.dart';
import 'package:zaudio/app/providers/repository_providers.dart';
import 'package:zaudio/app/repositories/item_repository.dart';
import 'package:zaudio/features/manage/ui/delete_item_dialog.dart';

import '../../../fakes/fake_api.dart';
import '../../../helpers/init_globals.dart';

final _user = UserDomain(
  id: 'u',
  username: 'u',
  userType: 'root',
  serverUrl: Uri.parse('http://localhost'),
);

class _FailingRepository extends ItemRepository {
  new() : super(FakeItemApi());

  @override
  Future<LibraryItem> getItem(
    String itemId, {
    bool isExpanded = true,
    bool includeProgress = false,
  }) async => throw const ApiException('offline');
}

void main() {
  setUpAll(initGlobals);
  tearDownAll(disposeGlobals);

  testWidgets('a failed item read shows a message and leaves the sheet open', (
    tester,
  ) async {
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          authenticatedUserProvider.overrideWith((ref) async => _user),
          itemRepositoryProvider.overrideWith(
            (ref, user) => _FailingRepository(),
          ),
        ],
        child: MaterialApp(
          scaffoldMessengerKey: globalMessengerKey,
          home: Scaffold(
            body: Consumer(
              builder: (context, ref, _) => TextButton(
                onPressed: () async {
                  await showDeleteItemDialog(context, ref, 'item-1');
                },
                child: const Text('remove'),
              ),
            ),
          ),
        ),
      ),
    );
    await tester.tap(find.text('remove'));
    await tester.pumpAndSettle();

    expect(find.text(l10n.removeItemFailed), findsOneWidget);
    expect(find.byType(AlertDialog), findsNothing);
    expect(tester.takeException(), isNull);
  });
}
