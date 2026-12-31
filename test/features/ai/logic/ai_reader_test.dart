import 'dart:typed_data';

import 'package:dio/dio.dart' show CancelToken;
import 'package:flutter_test/flutter_test.dart';
import 'package:zaudio/features/ai/logic/ai_reader.dart';
import 'package:zaudio/features/ai/logic/ask.dart';
import 'package:zaudio/features/ai/logic/book_info.dart';
import 'package:zaudio/features/ai/logic/recap.dart';
import 'package:zaudio/features/ai/logic/smart_query.dart';
import 'package:zaudio/features/ai/logic/text.dart';
import 'package:zaudio/features/ai/logic/tiers.dart';

import '../../../fakes/fake_ai.dart';
import '../../../helpers/init_globals.dart';

const _prompt = AiPrompt('system', 'user');

Answer _says(String text) =>
    (_, _) async => text;
Answer _fails(String why) =>
    (_, _) async => throw AiException(why);

BookInfo _book(String title, String genre) => BookInfo(
  id: title,
  title: title,
  author: 'Ann',
  series: null,
  sequence: null,
  genres: [genre],
  narrator: '',
  description: '',
  duration: const Duration(hours: 9),
  hasCover: false,
  state: .notStarted,
);

void main() {
  setUpAll(initGlobals);
  tearDownAll(disposeGlobals);

  group('the order of tiers', () {
    test('the phone answers first and the server hears nothing', () async {
      final server = FakeAiServer(answer: _says('server'));
      final result = await AiReader(
        route: .auto,
        phone: FakePhoneModel(small: _says('phone')),
        server: server,
      ).read(_prompt, (a) => a);

      expect(result.value, 'phone');
      expect(result.tier, AiTier.phone);
      expect(server.calls, isEmpty);
    });

    test('a tier that is not set up is passed over in silence', () async {
      final result = await AiReader(
        route: .auto,
        phone: FakePhoneModel(),
        server: FakeAiServer(answer: _says('server')),
      ).read(_prompt, (a) => a);

      expect(result.tier, AiTier.server);
      expect(result.failures, isEmpty);
    });

    test('a failure and an answer without sense go to the next tier', () async {
      final server = FakeAiServer(answer: _says('yes'));
      for (final phone in [_fails('hot'), _says('no')]) {
        final result = await AiReader(
          route: .auto,
          phone: FakePhoneModel(small: phone),
          server: server,
        ).read(_prompt, (a) => a == 'yes' ? a : null);

        expect(result.tier, AiTier.server);
        expect(result.failures.single.tier, AiTier.phone);
      }
    });

    test('phone only never reaches the server', () async {
      final server = FakeAiServer(answer: _says('server'));
      final reader = AiReader(
        route: .phoneOnly,
        phone: FakePhoneModel(small: _fails('hot')),
        server: server,
      );

      await expectLater(
        reader.read(_prompt, (a) => a),
        throwsA(isA<TiersExhausted>().having((e) => '$e', 'why', 'hot')),
      );
      expect(server.calls, isEmpty);
    });

    test(
      'choosing phone only while the phone thinks stops the server',
      () async {
        final server = FakeAiServer(answer: _says('server'));
        var route = AiRoute.auto;
        final reader = AiReader(
          route: route,
          routeNow: () => route,
          phone: FakePhoneModel(
            small: (_, _) async {
              route = .phoneOnly;
              throw const AiException('hot');
            },
          ),
          server: server,
        );

        await expectLater(
          reader.read(_prompt, (a) => a),
          throwsA(isA<TiersExhausted>()),
        );
        expect(server.calls, isEmpty);
      },
    );

    test('stopping it does not start the next tier', () async {
      final server = FakeAiServer(answer: _says('server'));
      final reader = AiReader(
        route: .auto,
        phone: FakePhoneModel(small: (_, _) async => throw const AiCancelled()),
        server: server,
      );

      await expectLater(
        reader.read(_prompt, (a) => a),
        throwsA(isA<AiCancelled>()),
      );
      expect(server.calls, isEmpty);
    });
  });

  group('asking', () {
    final books = [_book('Night Road', 'Horror'), _book('Sun', 'Romance')];

    test('a model names the genre and the rules find the book', () async {
      final answer = await askModel(
        'something spooky',
        books,
        AiReader(
          route: .auto,
          phone: FakePhoneModel(small: _says('{"genres":["Horror"]}')),
        ),
      );
      expect([for (final b in answer.books) b.title], ['Night Road']);
      expect(answer.tier, AiTier.phone);
      // "spooky" itself is in no book, and the owner should know.
      expect(answer.closest, isTrue);
    });

    test('words that fit nothing give way to the genre, and it says so', () {
      final answer = answerWith(
        const SmartQuery(genres: ['Horror'], words: ['submarine']),
        books,
      );
      expect(answer.closest, isTrue);
      expect(answer.books.single.title, 'Night Road');
    });

    test('without any model the rules stand, with no error', () async {
      final answer = await askModel(
        'spooky',
        books,
        AiReader(route: .auto, phone: FakePhoneModel()),
      );
      expect(answer.books, isEmpty);
      expect(answer.tier, isNull);
      expect(answer.failure, isNull);
    });
  });

  group('recap', () {
    Future<Uint8List> audio() async => Uint8List(4);

    test('the small model on the phone never writes it', () async {
      final server = FakeAiServer(
        heard: 'Ann ran.',
        answer: _says('Ann ran away. She was'),
      );
      final stages = <RecapStage>[];
      final recap = await makeRecap(
        AiReader(
          route: .auto,
          phone: FakePhoneModel(small: _says('Wrong.')),
          server: server,
        ),
        audio: audio,
        onStage: stages.add,
        cancel: CancelToken(),
      );

      // The half sentence at the end is dropped.
      expect(recap.summary, 'Ann ran away.');
      expect(recap.tier, AiTier.server);
      expect(stages, RecapStage.values);
      expect(server.calls, ['warm', 'transcribe', 'chat']);
    });

    test('what was said is kept when no model can sum it up', () async {
      final recap = await makeRecap(
        AiReader(
          route: .auto,
          phone: FakePhoneModel(),
          server: FakeAiServer(heard: 'Ann ran.', answer: _fails('Busy.')),
        ),
        audio: audio,
        onStage: (_) {},
        cancel: CancelToken(),
      );
      expect(recap.heard, 'Ann ran.');
      expect(recap.summary, isNull);
      expect(recap.failure, 'Busy.');
    });

    test('phone only sends no audio', () async {
      final server = FakeAiServer(heard: 'x', answer: _says('x'));
      final reader = AiReader(
        route: .phoneOnly,
        phone: FakePhoneModel(large: _says('x')),
        server: server,
      );
      await expectLater(
        makeRecap(reader, audio: audio, onStage: (_) {}, cancel: CancelToken()),
        throwsA(isA<AiException>()),
      );
      expect(server.calls, isEmpty);
    });

    test('closing it while the audio is cut sends no audio', () async {
      final server = FakeAiServer(heard: 'x', answer: _says('x'));
      final cancel = CancelToken();
      await expectLater(
        makeRecap(
          AiReader(route: .auto, phone: FakePhoneModel(), server: server),
          audio: () async {
            cancel.cancel();
            return Uint8List(4);
          },
          onStage: (_) {},
          cancel: cancel,
        ),
        throwsA(isA<AiCancelled>()),
      );
      expect(server.calls, isNot(contains('transcribe')));
    });

    test('long speech keeps its end', () {
      final prompt = recapPrompt('${'a' * 6000}end');
      expect(prompt.user, endsWith('end'));
      expect(prompt.user.length + prompt.system.length, lessThan(5400));
    });
  });

  test('chat marks and half sentences are removed', () {
    expect(
      sentences('**Ann** left. Bo stayed. And th', 4),
      'Ann left. Bo stayed.',
    );
    expect(sentences('no end', 4), isNull);
    expect(
      sentences(
        'Mr. Hill left. Mrs. Hill, aged 3.5, stayed. Mr. Hill left.',
        4,
      ),
      'Mr. Hill left. Mrs. Hill, aged 3.5, stayed.',
    );
    expect(sentences('他走了。她留下了。', 1), '他走了。');
  });
}
