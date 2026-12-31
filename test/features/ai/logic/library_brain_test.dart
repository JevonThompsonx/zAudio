import 'package:flutter_test/flutter_test.dart';
import 'package:zaudio/features/ai/logic/book_info.dart';
import 'package:zaudio/features/ai/logic/cleanup.dart';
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
