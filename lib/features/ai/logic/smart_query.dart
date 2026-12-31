import 'dart:convert';

import 'package:zaudio/features/ai/logic/book_info.dart';

const _shortHours = 6;
const _longHours = 15;

/// Words that say nothing about which book is wanted.
const _filler = {
  'a', 'an', 'and', 'am', 'any', 'are', 'audiobook', 'audiobooks', 'book', //
  'books', 'by', 'can', 'do', 'find', 'for', 'from', 'give', 'have', 'haven',
  'i', 'im', 'in', 'is', 'it', 'listen', 'me', 'my', 'new', 'not', 'novel',
  'of', 'on', 'one', 'or', 'please', 'read', 'show', 'some', 'something',
  'story', 'that', 'the', 'to', 'want', 'what', 'with', 'yet', 'you',
};

/// What a sentence asks for. Code does the filtering; a model may only help to
/// read the sentence.
class SmartQuery {
  const new({
    this.genres = const [],
    this.state,
    this.minHours,
    this.maxHours,
    this.words = const [],
  });

  /// Any of these.
  final List<String> genres;
  final ReadState? state;
  final num? minHours;
  final num? maxHours;

  /// All of these, in the title, author, series, narrator or description.
  final List<String> words;

  bool matches(BookInfo book) {
    final hours = book.duration.inMinutes / 60;
    if (state != null && book.state != state) return false;
    if (minHours != null && hours < minHours!) return false;
    if (maxHours != null && hours > maxHours!) return false;
    if (genres.isNotEmpty &&
        !genres.any(
          (g) => book.genres.any((b) => b.toLowerCase() == g.toLowerCase()),
        )) {
      return false;
    }
    final text = [
      book.title,
      book.author,
      book.series ?? '',
      book.narrator,
      book.description,
    ].join(' ').toLowerCase();
    return words.every(text.contains);
  }

  static SmartQuery parse(String input, List<String> genres) {
    var text = ' ${input.toLowerCase().replaceAll(RegExp("['’]"), '')} ';

    bool take(String pattern) {
      final found = RegExp(pattern);
      if (!found.hasMatch(text)) return false;
      text = text.replaceAll(found, ' ');
      return true;
    }

    num? hours(String pattern) {
      final match = RegExp('$pattern (\\d+) ?(hours?|hrs?|h)\\b')
          .firstMatch(text);
      if (match == null) return null;
      text = text.replaceFirst(match.group(0)!, ' ');
      return num.parse(match.group(match.groupCount - 1)!);
    }

    var maxHours = hours(r'\b(under|less than|below|at most)');
    var minHours = hours(r'\b(over|more than|above|at least)');
    if (take(r'\bshort\b')) maxHours ??= _shortHours;
    if (take(r'\blong\b')) minHours ??= _longHours;

    ReadState? state;
    if (take(r'\b(not|havent|never) (yet )?(started|read|listened)( to)?\b') ||
        take(r'\bunread\b') ||
        take(r'\bnew to me\b')) {
      state = .notStarted;
    } else if (take(r'\b(in the middle of|in progress|started)\b')) {
      state = .inProgress;
    } else if (take(r'\bfinished\b')) {
      state = .finished;
    }

    final wanted = [
      for (final genre in genres)
        if (take('\\b${RegExp.escape(genre.toLowerCase())}\\b')) genre,
    ];

    return SmartQuery(
      genres: wanted,
      state: state,
      minHours: minHours,
      maxHours: maxHours,
      words: [
        for (final word in text.split(RegExp(r'[^\p{L}\p{N}]+', unicode: true)))
          if (word.length > 1 && !_filler.contains(word)) word,
      ],
    );
  }

  static String prompt(List<String> genres) =>
      'Turn the wish for an audiobook into JSON: '
      '{"genres":[],"state":"","max_hours":null,"min_hours":null,"words":[]}. '
      'genres only from: ${genres.join(', ')}. '
      'state is "notStarted", "inProgress", "finished" or "". '
      'words are names or subjects copied from the wish. Answer with JSON only.';

  /// Reads a model's answer. Values that are not in [genres] or [input] are
  /// dropped, so a model cannot make up what was asked.
  static SmartQuery? fromModel(
    String answer, {
    required String input,
    required List<String> genres,
  }) {
    final start = answer.indexOf('{');
    final end = answer.lastIndexOf('}');
    if (start < 0 || end < start) return null;
    final Object? json;
    try {
      json = jsonDecode(answer.substring(start, end + 1));
    } on FormatException {
      return null;
    }
    if (json is! Map<String, dynamic>) return null;

    final said = input.toLowerCase();
    List<String> strings(Object? value) =>
        value is List ? value.whereType<String>().toList() : const [];
    num? number(Object? value) =>
        value is num && said.contains('${value.toInt()}') ? value : null;
    final named = strings(json['genres']).map((g) => g.toLowerCase()).toSet();
    // "short" and "long" carry no number; the plain parser knows them.
    final plain = parse(input, genres);

    return SmartQuery(
      genres: [
        for (final genre in genres)
          if (named.contains(genre.toLowerCase())) genre,
      ],
      state: ReadState.values.asNameMap()[json['state']],
      maxHours: number(json['max_hours']) ?? plain.maxHours,
      minHours: number(json['min_hours']) ?? plain.minHours,
      words: [
        for (final word in strings(json['words']))
          if (said.contains(word.toLowerCase())) word.toLowerCase(),
      ],
    );
  }
}
