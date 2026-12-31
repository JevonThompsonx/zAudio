import 'package:flutter_test/flutter_test.dart';
import 'package:zaudio/features/ai/logic/ask.dart';
import 'package:zaudio/features/ai/logic/book_info.dart';
import 'package:zaudio/features/ai/logic/cleanup.dart';
import 'package:zaudio/features/ai/logic/genre_hint.dart';
import 'package:zaudio/features/ai/logic/smart_query.dart';
import 'package:zaudio/features/ai/logic/suggestions.dart';

BookInfo book(
  String id, {
  String? title,
  String author = 'Ann',
  String? series,
  double? sequence,
  List<String> genres = const ['Fantasy'],
  int hours = 10,
  ReadState state = .notStarted,
  bool hasCover = true,
  String description = 'About a thing.',
}) => BookInfo(
  id: id,
  title: title ?? id,
  author: author,
  series: series,
  sequence: sequence,
  genres: genres,
  narrator: '',
  description: description,
  duration: Duration(hours: hours),
  hasCover: hasCover,
  state: state,
);

const genres = ['Fantasy', 'Science Fiction', 'History'];

List<String> ids(Iterable<BookInfo> books) => [for (final b in books) b.id];

void main() {
  group('asking the library', () {
    final books = [
      book('short', hours: 4),
      book('long', hours: 30),
      book('started', hours: 4, state: .inProgress),
      book('space', hours: 4, genres: ['Science Fiction']),
      book('dragons', hours: 4, title: 'The Dragon Road'),
    ];

    List<String> ask(String text) =>
        ids(books.where(SmartQuery.parse(text, genres).matches));

    test('length, genre and state combine', () {
      expect(ask('a short fantasy I have not started'), ['short', 'dragons']);
    });

    test('hours are read as given', () {
      expect(ask('over 20 hours'), ['long']);
      expect(ask('under 5 hours science fiction'), ['space']);
    });

    test('other words must appear in the book', () {
      expect(ask('something with a dragon'), ['dragons']);
    });

    test('started books', () {
      expect(ask('what am I in the middle of'), ['started']);
    });

    test('a model answer is kept only where it names known values', () {
      final query = SmartQuery.fromModel(
        '```json\n{"genres":["history","Cooking"],"state":"finished", '
        '"max_hours":99,"words":["rome"]}\n```',
        input: 'that roman history one I finished',
        genres: genres,
      )!;

      expect(query.genres, ['History']);
      expect(query.state, ReadState.finished);
      // 99 was never said.
      expect(query.maxHours, isNull);
      // Neither was "rome".
      expect(query.words, isEmpty);
    });

    test('a word starts where a word starts, and plurals are found', () {
      expect(ask('dragons'), ['dragons']);
      expect(ask('ragon'), isEmpty);
    });

    test('a long genre is not read as the short one inside it', () {
      final query = SmartQuery.parse('science fiction', [
        'Fiction',
        'Science Fiction',
      ]);
      expect(query.genres, ['Science Fiction']);
      expect(query.words, isEmpty);
    });

    test('not finished is not the same as finished', () {
      final shelf = [
        book('new'),
        book('half', state: .inProgress),
        book('done', state: .finished),
      ];
      final query = SmartQuery.parse('books I have not finished', genres);
      expect(ids(query.search(shelf)), ['half', 'new']);
    });

    test('a title with "short" in it is found whatever its length', () {
      final shelf = [
        book('1', title: 'A Short History of Nearly Everything', hours: 18),
        book('2', hours: 2),
      ];
      expect(ids(answerWithRules('a short history', shelf).books), ['1']);
      expect(ids(answerWithRules('short', shelf).books), ['2']);
    });

    test('a title that has the word comes before a description', () {
      final found = SmartQuery.parse('rome', genres).search([
        book('a', description: 'Set in Rome.'),
        book('b', title: 'Rome'),
      ]);
      expect(ids(found), ['b', 'a']);
    });

    test('a model that adds nothing is no answer, not every book', () {
      for (final empty in ['{}', '{"genres":[],"words":["the moon"]}']) {
        expect(
          SmartQuery.fromModel(empty, input: 'something nice', genres: genres),
          isNull,
        );
      }
    });

    test('the prompt fits the small model, however many genres there are', () {
      final prompt = SmartQuery.prompt('wish ' * 200, [
        for (var i = 0; i < 500; i++) 'Genre number $i',
      ]);
      expect(prompt.system.length + prompt.user.length, lessThan(2400));
    });

    test('an answer that is not JSON is no answer', () {
      expect(SmartQuery.fromModel('sure!', input: 'x', genres: genres), isNull);
    });
  });

  group('what next', () {
    test('the next book of a series comes first, with its reason', () {
      final picks = whatNext([
        book('one', series: 'Road', sequence: 1, state: .finished),
        book('three', series: 'Road', sequence: 3),
        book('two', series: 'Road', sequence: 2),
        book('other', author: 'Bo', genres: ['History']),
      ]);

      expect(picks.first.book.id, 'two');
      expect(picks.first.reason, PickReason.nextInSeries);
      expect(picks.first.detail, 'Road');
      expect(ids(picks.map((p) => p.book)), isNot(contains('other')));
    });

    test('the one after the last finished, not one skipped long ago', () {
      final picks = whatNext([
        book('one', series: 'Road', sequence: 1),
        book('two', series: 'Road', sequence: 2, state: .finished),
        book('three', series: 'Road', sequence: 3),
      ]);
      expect(ids(picks.map((p) => p.book)), ['three']);
    });

    test('a series that is being heard waits', () {
      final picks = whatNext([
        book('one', series: 'Road', sequence: 1, state: .finished),
        book('two', series: 'Road', sequence: 2, state: .inProgress),
        book('three', series: 'Road', sequence: 3),
      ]);
      expect(picks, isEmpty);
    });

    test('same author beats same genre', () {
      final picks = whatNext([
        book('read', state: .finished),
        book('genre', author: 'Bo'),
        book('author', genres: ['History']),
      ]);

      expect(ids(picks.map((p) => p.book)), ['author', 'genre']);
    });

    test('nothing finished means nothing to suggest', () {
      expect(whatNext([book('a')]), isEmpty);
    });
  });

  group('cleanup', () {
    test('a file name is tidied, a clean title is left alone', () {
      expect(tidyTitle('01 - The_Dragon_Road (Unabridged)'), 'The Dragon Road');
      expect(tidyTitle('The Dragon Road'), isNull);
      expect(tidyTitle('1984'), isNull);
      expect(tidyTitle('11.22.63'), isNull);
      expect(tidyTitle('2001 - A Space Odyssey'), isNull);
    });

    test('only the titles that were changed can be undone', () async {
      final sent = <String>[];
      final done = await renameAll(
        [(id: '1', from: 'a_b', to: 'a b'), (id: '2', from: 'c_d', to: 'c d')],
        (id, title) async {
          if (id == '2') throw Exception('offline');
          sent.add(title);
        },
      );
      expect(sent, ['a b']);
      expect(done.single.undone, (id: '1', from: 'a b', to: 'a_b'));
    });

    test('the same title and author twice is a duplicate', () {
      final groups = findDuplicates([
        book('1', title: '01 - The_Road (Unabridged)'),
        book('2', title: 'The Road'),
        book('3', title: 'The Road', author: 'Bo'),
      ]);
      expect(ids(groups.single), ['1', '2']);
    });

    test('a suggested genre must be one the library has', () {
      expect(genresFrom('{"genres":["history","Cooking"]}', genres), [
        'History',
      ]);
      expect(genresFrom('{"genres":["Cooking"]}', genres), isNull);
    });

    test('books with something missing are listed with what', () {
      final issues = findIssues([
        book('fine'),
        book('bare', author: '', hasCover: false, description: '', genres: []),
      ]);

      expect(issues.single.book.id, 'bare');
      expect(issues.single.missing, Missing.values);
    });
  });
}
