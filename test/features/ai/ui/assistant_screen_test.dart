import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_riverpod/misc.dart' show Override;
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:zaudio/api/abs/abs_api.dart';
import 'package:zaudio/app/init.dart';
import 'package:zaudio/app/models/user.dart';
import 'package:zaudio/app/providers/api_providers.dart';
import 'package:zaudio/app/providers/authenticated_user_provider.dart';
import 'package:zaudio/app/providers/connection_providers.dart';
import 'package:zaudio/app/providers/repository_providers.dart';
import 'package:zaudio/app/providers/settings_provider.dart';
import 'package:zaudio/app/providers/user_provider.dart';
import 'package:zaudio/app/repositories/item_repository.dart';
import 'package:zaudio/features/ai/logic/ai_reader.dart';
import 'package:zaudio/features/ai/logic/assistant_providers.dart';
import 'package:zaudio/features/ai/logic/book_info.dart';
import 'package:zaudio/features/ai/logic/phone_model.dart';
import 'package:zaudio/features/ai/logic/services.dart';
import 'package:zaudio/features/ai/logic/tiers.dart';
import 'package:zaudio/features/ai/ui/assistant_screen.dart';
import 'package:zaudio/features/ai/ui/recap_dialog.dart';
import 'package:zaudio/features/ai/ui/servers_screen.dart';
import 'package:zaudio/shared/helpers/helpers.dart';

import '../../../fakes/fake_ai.dart';
import '../../../fakes/fake_api.dart';
import '../../../fakes/fake_recap.dart';
import '../../../helpers/init_globals.dart';

final _user = UserDomain(
  id: 'u',
  username: 'u',
  userType: 'root',
  serverUrl: Uri.parse('http://localhost'),
);

LibraryItem _bookItem({String id = 'item-1'}) => LibraryItem(
  id: id,
  libraryId: 'lib-1',
  addedAt: DateTime(2026),
  updatedAt: DateTime(2026),
  isMissing: false,
  mediaType: .book,
  media: Media.book(
    id: id,
    metadata: const MediaMetadata.book(
      title: 'Test Book',
      authorName: 'Author',
    ),
    audioFiles: [
      AudioFile(
        ino: 'ino-1',
        metadata: FileMetadata(
          filename: 'audio1.mp3',
          ext: 'mp3',
          path: '/path/audio1.mp3',
          relPath: 'book/audio1.mp3',
          size: 1000,
          mtime: DateTime(2026),
          ctime: DateTime(2026),
          birthtime: DateTime(2026),
        ),
        index: 1,
      ),
    ],
    tracks: [
      const AudioTrack(
        index: 1,
        startOffset: Duration.zero,
        duration: Duration.zero,
        title: 'Track 1',
        contentUrl: 'http://server/track1',
      ),
    ],
  ),
  relPath: 'book',
);

class _Items extends ItemRepository {
  new(this.rename) : super(FakeItemApi());

  final Future<void> Function(String id, String title) rename;

  @override
  Future<LibraryItem> updateMetadata(
    String itemId, {
    UpdateItemMediaReqParams? parameters,
  }) async {
    final metadata = (parameters! as UpdateBookReqParams).metadata!;
    await rename(itemId, metadata.title!);
    return _bookItem();
  }
}

BookInfo _book(
  String title, {
  String? id,
  String genre = 'Horror',
  ReadState state = .notStarted,
}) => BookInfo(
  id: id ?? title,
  title: title,
  author: 'Ann',
  series: null,
  sequence: null,
  genres: genre.isEmpty ? [] : [genre],
  narrator: '',
  description: 'About a thing.',
  duration: const Duration(hours: 4),
  hasCover: false,
  state: state,
);

PhoneModelInfo _model(PhoneModelState state, {int done = 0}) => PhoneModelInfo(
  id: 'small',
  credit: 'Small · Apache 2.0',
  bytes: 487000000,
  done: done,
  state: state,
  writes: false,
  tooBig: false,
);

class _FlakyPhone extends FakePhoneModel {
  new(List<PhoneModelInfo> models) : super(models: models);

  var watches = 0;

  @override
  Stream<List<PhoneModelInfo>> watch() async* {
    watches++;
    if (watches == 1) throw StateError('the event channel failed');
    yield models;
  }
}

void main() {
  setUpAll(initGlobals);
  tearDownAll(disposeGlobals);

  Future<void> show(
    WidgetTester tester,
    Widget screen, {
    List<BookInfo> books = const [],
    FakePhoneModel? phone,
    FakeServiceStore? store,
    AiRoute route = .auto,
    ConnectionType connection = .wifi,
    List<Override> more = const [],
  }) async {
    // A narrow phone with large text: nothing may overflow.
    tester.view.physicalSize = const Size(360, 740);
    tester.view.devicePixelRatio = 1;
    tester.platformDispatcher.textScaleFactorTestValue = 1.5;
    addTearDown(tester.view.reset);
    addTearDown(tester.platformDispatcher.clearAllTestValues);
    await tester.pumpWidget(
      ProviderScope(
        overrides: [
          assistantBooksProvider.overrideWith((ref) async => books),
          aiRouteProvider.overrideWithValue(route),
          phoneModelProvider.overrideWithValue(phone ?? FakePhoneModel()),
          serviceStoreProvider.overrideWithValue(store ?? FakeServiceStore()),
          connectionTypeProvider.overrideWithValue(connection),
          canUserUpdateProvider.overrideWith((ref) async => true),
          ...more,
        ],
        child: MaterialApp(home: Scaffold(body: screen)),
      ),
    );
    await tester.pumpAndSettle();
  }

  Future<void> tapOn(WidgetTester tester, Finder button) async {
    await tester.ensureVisible(button);
    await tester.pumpAndSettle();
    await tester.tap(button);
    await tester.pumpAndSettle();
  }

  Future<void> openTab(WidgetTester tester, String name) async {
    await tester.ensureVisible(find.text(name).first);
    await tester.tap(find.text(name).first);
    await tester.pumpAndSettle();
  }

  testWidgets('an example is asked and says that rules read it', (
    tester,
  ) async {
    await show(
      tester,
      const AssistantScreen(),
      books: [
        _book('Night Road'),
        _book('Old', state: .inProgress),
      ],
    );
    await tester.tap(find.text(l10n.askExampleShort));
    await tester.pumpAndSettle();

    expect(find.text('Night Road'), findsOneWidget);
    expect(find.text('Old'), findsNothing);
    expect(find.textContaining(l10n.readByRules), findsOneWidget);
    expect(tester.takeException(), isNull);
  });

  testWidgets('a model on the phone helps when rules find nothing', (
    tester,
  ) async {
    await show(
      tester,
      const AssistantScreen(),
      books: [
        _book('Night Road'),
        _book('Sun', genre: 'Romance'),
      ],
      phone: FakePhoneModel(small: (_, _) async => '{"genres":["Horror"]}'),
    );
    await tester.enterText(find.byType(TextField), 'something spooky');
    await tester.testTextInput.receiveAction(.search);
    await tester.pumpAndSettle();

    expect(find.text('Night Road'), findsOneWidget);
    expect(find.text('Sun'), findsNothing);
    expect(find.textContaining(l10n.readOnPhone), findsOneWidget);
  });

  testWidgets('a model is asked about the submitted wish, not later edits', (
    tester,
  ) async {
    final gate = Completer<AiReader>();
    String? asked;
    final phone = FakePhoneModel(
      small: (_, user) async {
        asked = user;
        return '{"genres":["Horror"]}';
      },
    );
    await show(
      tester,
      const AssistantScreen(),
      books: [_book('Night Road')],
      phone: phone,
      more: [aiReaderProvider.overrideWith((ref) => gate.future)],
    );
    await tester.enterText(find.byType(TextField), 'something spooky');
    await tester.testTextInput.receiveAction(.search);
    await tester.pump();
    await tester.enterText(find.byType(TextField), 'something else');
    gate.complete(AiReader(route: .auto, phone: phone));
    await tester.pumpAndSettle();

    expect(asked, isNotNull);
    expect(asked, contains('something spooky'));
    expect(asked, isNot(contains('something else')));
  });

  testWidgets('with nothing set up it offers to set up AI', (tester) async {
    await show(tester, const AssistantScreen(), books: [_book('Night Road')]);
    await tester.enterText(find.byType(TextField), 'submarines');
    await tester.testTextInput.receiveAction(.search);
    await tester.pumpAndSettle();

    expect(find.text(l10n.nothingFound), findsOneWidget);
    expect(find.text(l10n.setUpAi), findsOneWidget);
  });

  testWidgets('tidying many titles shows each change and can be refused', (
    tester,
  ) async {
    await show(
      tester,
      const AssistantScreen(),
      books: [_book('Night_Road'), _book('Old_Sun')],
    );
    await openTab(tester, l10n.cleanUp);
    await tester.tap(find.textContaining(l10n.filterTitles));
    await tester.pumpAndSettle();
    await tester.tap(find.text(l10n.tidyTitles(2)));
    await tester.pumpAndSettle();

    final dialog = find.byType(AlertDialog);
    for (final text in ['Night_Road', 'Night Road', 'Old_Sun', 'Old Sun']) {
      expect(
        find.descendant(
          of: dialog,
          matching: find.text(text, skipOffstage: false),
        ),
        findsOneWidget,
      );
    }
    await tester.tap(find.text(l10n.cancel));
    await tester.pumpAndSettle();
    expect(dialog, findsNothing);
    expect(tester.takeException(), isNull);
  });

  testWidgets('suggestions and the request tab show without servers', (
    tester,
  ) async {
    await show(
      tester,
      const AssistantScreen(),
      books: [
        _book('Read', state: .finished),
        _book('Next'),
      ],
    );
    await openTab(tester, l10n.whatNext);
    expect(find.text('Next'), findsOneWidget);
    expect(find.text(l10n.surpriseMe), findsOneWidget);
    await openTab(tester, l10n.request);
    expect(find.text(l10n.zmediaNotSetUp), findsOneWidget);
    expect(tester.takeException(), isNull);
  });

  testWidgets('a download over mobile data is asked about first', (
    tester,
  ) async {
    final phone = FakePhoneModel(models: [_model(.missing)]);
    await show(
      tester,
      const ServersScreen(),
      phone: phone,
      connection: .mobile,
    );
    final button = find.text(
      l10n.downloadSize(formatBytes(487000000, useBinary: false)),
    );
    await tapOn(tester, button);
    expect(phone.actions, isEmpty);

    await tester.tap(find.text(l10n.download));
    await tester.pumpAndSettle();
    expect(phone.actions, ['download small']);
    expect(tester.takeException(), isNull);
  });

  testWidgets('a failed model list says so and can be tried again', (
    tester,
  ) async {
    final phone = _FlakyPhone([_model(.missing)]);
    await show(tester, const ServersScreen(), phone: phone);

    expect(find.text(l10n.phoneModelsError), findsOneWidget);
    expect(find.text(l10n.retry), findsOneWidget);
    expect(phone.watches, 1);

    await tapOn(tester, find.text(l10n.retry));

    expect(phone.watches, 2);
    expect(find.text(l10n.phoneModelsUnavailable), findsNothing);
    expect(
      find.text(l10n.downloadSize(formatBytes(487000000, useBinary: false))),
      findsOneWidget,
    );
  });

  testWidgets('the test button shows what the model on the phone says', (
    tester,
  ) async {
    await show(
      tester,
      const ServersScreen(),
      phone: FakePhoneModel(
        models: [_model(.installed)],
        small: (_, _) async => 'It rests the eyes.',
      ),
    );
    await tapOn(tester, find.text(l10n.test));
    expect(find.textContaining('It rests the eyes.'), findsOneWidget);
  });

  testWidgets('a key is not sent in the open without a yes', (tester) async {
    final store = FakeServiceStore();
    await show(tester, const ServersScreen(), store: store);
    final save = find.text(l10n.saveAndTest).first;
    final fields = find.byType(TextField);
    await tester.enterText(fields.at(0), 'http://ai.example.com');
    await tester.enterText(fields.at(1), 'sesame');
    await tapOn(tester, save);

    expect(find.text(l10n.serverNotEncryptedTitle), findsOneWidget);
    await tester.tap(find.text(l10n.cancel));
    await tester.pumpAndSettle();
    expect(store.saved, isEmpty);
  });

  testWidgets('phone only saves a server without calling it', (tester) async {
    final store = FakeServiceStore();
    await show(tester, const ServersScreen(), store: store, route: .phoneOnly);
    final fields = find.byType(TextField);
    await tester.enterText(fields.at(0), 'ai.example.com');
    await tester.enterText(fields.at(1), 'sesame');
    await tapOn(tester, find.text(l10n.saveAndTest).first);

    expect(find.text(l10n.savedNotTested), findsOneWidget);
    expect(store.saved[ServiceKind.ai]!.url, 'https://ai.example.com');
  });

  testWidgets('a batch goes on after leaving, and undo still works', (
    tester,
  ) async {
    final titles = {'1': 'Night_Road', '2': 'Old_Sun'};
    final gate = Completer<void>();
    final repository = _Items((id, title) async {
      await gate.future;
      titles[id] = title;
    });
    await show(
      tester,
      Builder(
        builder: (context) => TextButton(
          onPressed: () => Navigator.of(context).push(
            MaterialPageRoute<void>(builder: (_) => const AssistantScreen()),
          ),
          child: const Text('open'),
        ),
      ),
      books: [
        for (final MapEntry(:key, :value) in titles.entries)
          _book(value, id: key),
      ],
      more: [
        authenticatedUserProvider.overrideWith((ref) async => _user),
        itemRepositoryProvider.overrideWith((ref, user) => repository),
      ],
    );
    await tester.tap(find.text('open'));
    await tester.pumpAndSettle();
    await openTab(tester, l10n.cleanUp);
    await tapOn(tester, find.textContaining(l10n.filterTitles));
    await tapOn(tester, find.text(l10n.tidyTitles(2)));
    await tester.tap(find.text(l10n.tidyTitles(2)).last);
    await tester.pump();
    await tester.pageBack();
    await tester.pump(const Duration(seconds: 1));
    gate.complete();
    await tester.pumpAndSettle();
    expect(titles.values, ['Night Road', 'Old Sun']);

    await tester.tap(find.text(l10n.undo));
    await tester.pumpAndSettle();
    expect(titles.values, ['Night_Road', 'Old_Sun']);
  });

  testWidgets('a recap without a server says what is missing', (tester) async {
    await show(tester, const RecapDialog('id', Duration(minutes: 5)));
    expect(find.text(l10n.recapNotSetUp), findsOneWidget);
    expect(find.text(l10n.setUp), findsOneWidget);
  });

  testWidgets('phone only turns a recap off even with a server', (
    tester,
  ) async {
    await show(
      tester,
      const RecapDialog('id', Duration(minutes: 5)),
      route: .phoneOnly,
      store: FakeServiceStore({ServiceKind.ai: const Service('http://a', 'k')}),
    );
    expect(find.text(l10n.recapNotSetUp), findsOneWidget);
  });

  testWidgets('retrying a failed summary does not send the audio again', (
    tester,
  ) async {
    var fail = true;
    final server = FakeAiServer(
      heard: 'The words that were said.',
      answer: (_, _) async {
        if (fail) throw const AiException('down');
        return 'A short summary.';
      },
    );
    final recapServer = FakeRecapServer();
    final client = ApiClient(
      baseUrl: Uri.parse('https://abs.example'),
      interceptors: [recapServer],
    );
    await show(
      tester,
      const RecapDialog('item-1', Duration(seconds: 4)),
      more: [
        authenticatedUserProvider.overrideWith((ref) async => _user),
        apiClientProvider.overrideWith((ref, user) => client),
        aiReaderProvider.overrideWith(
          (ref) =>
              AiReader(route: .auto, phone: FakePhoneModel(), server: server),
        ),
      ],
    );

    expect(server.calls, ['warm', 'transcribe', 'chat']);
    fail = false;
    await tapOn(tester, find.text(l10n.retry));

    expect(server.calls, ['warm', 'transcribe', 'chat', 'chat']);
    expect(find.text('A short summary.'), findsOneWidget);
  });
}
