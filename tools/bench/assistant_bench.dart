// Times the assistant's plain-code work over a made-up library.
//   flutter test tools/bench/assistant_bench.dart
// Every line: name, then median, p95, min, max and interquartile range in ms.
// It runs in the JIT of this computer, so compare two runs with each other and
// do not read the numbers as the times on a phone.
import 'dart:io';
import 'dart:math';

import 'package:flutter_test/flutter_test.dart';
import 'package:zaudio/features/ai/logic/ask.dart';
import 'package:zaudio/features/ai/logic/book_info.dart';
import 'package:zaudio/features/ai/logic/cleanup.dart';
import 'package:zaudio/features/ai/logic/suggestions.dart';

const _runs = 15;
const _warmups = 3;

const _books = 5000;

void main() => test('assistant', () {
  final books = library(_books);
  final work = <String, Object? Function()>{
    'ask, two words': () =>
        answerWithRules('dragon kingdom', books).books.length,
    'ask, genre and word': () =>
        answerWithRules('short fantasy about wizards', books).books.length,
    'ask, no match': () =>
        answerWithRules('zeppelin maintenance manual', books).books.length,
    'clean up': () =>
        findIssues(books).length * 100000 + findDuplicates(books).length,
    'what next': () => whatNext(books).map((p) => p.book.id).join(','),
  };
  for (final MapEntry(key: name, value: run) in work.entries) {
    Object? result;
    final times = <double>[];
    for (var i = -_warmups; i < _runs; i++) {
      final watch = Stopwatch()..start();
      result = run();
      if (i >= 0) times.add(watch.elapsedMicroseconds / 1000);
    }
    times.sort();
    String at(double part) =>
        times[((times.length - 1) * part).round()].toStringAsFixed(2);
    final spread =
        times[((_runs - 1) * .75).round()] - times[((_runs - 1) * .25).round()];
    stdout.writeln(
      '${name.padRight(20)} median ${at(.5)}  p95 ${at(.95)}  min ${at(0)}  '
      'max ${at(1)}  iqr ${spread.toStringAsFixed(2)}  result $result',
    );
  }
});

List<BookInfo> library(int size) {
  final random = Random(7);
  const words = [
    'dragon', 'Kingdom', 'Shadow', 'winter', 'Empire', 'river', 'Crown', //
    'Night', 'wizard', 'Garden', 'Storm', 'silent', 'Ocean', 'Été', 'Star',
    'toward', 'Iron', 'glass', 'Memory', 'Road',
  ];
  const genres = [
    'Fantasy', 'Science Fiction', 'Fiction', 'History', 'Biography', //
    'Mystery', 'Romance', 'Horror', 'Self-Help', 'Young Adult',
  ];
  String some(int count) =>
      [for (var i = 0; i < count; i++) words[random.nextInt(words.length)]]
          .join(' ');

  return [
    for (var i = 0; i < size; i++)
      BookInfo(
        id: '$i',
        title: switch (i % 10) {
          0 => '0${i % 9} - ${some(3)} (Unabridged)',
          1 => some(3).replaceAll(' ', '_'),
          _ => '${some(3)} ${i ~/ 2}',
        },
        author: 'Author ${random.nextInt(size ~/ 5 + 1)}',
        series: i.isEven ? 'Series ${i ~/ 10}' : null,
        sequence: i.isEven ? (i % 10) / 2 + 1 : null,
        genres: [genres[random.nextInt(genres.length)]],
        narrator: 'Narrator ${random.nextInt(200)}',
        description: some(120),
        duration: Duration(minutes: 60 + random.nextInt(1800)),
        hasCover: i % 20 != 0,
        state: ReadState.values[random.nextInt(3)],
      ),
  ];
}
