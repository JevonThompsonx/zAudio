import 'package:zaudio/features/ai/logic/ai_reader.dart';
import 'package:zaudio/features/ai/logic/book_info.dart';
import 'package:zaudio/features/ai/logic/text.dart';

const _shortHours = 6;
const _longHours = 15;

final _apostrophes = RegExp("['’]");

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
    this.notFinished = false,
    this.minHours,
    this.maxHours,
    this.words = const [],
  });

  /// Any of these.
  final List<String> genres;
  final ReadState? state;

  /// Started or not, but not finished.
  final bool notFinished;
  final num? minHours;
  final num? maxHours;

  /// All of these, in the title, author, series, narrator or description.
  final List<String> words;

  SmartQuery withoutWords() => SmartQuery(
    genres: genres,
    state: state,
    notFinished: notFinished,
    minHours: minHours,
    maxHours: maxHours,
  );

  bool matches(BookInfo book) {
    final hours = book.duration.inMinutes / 60;
    if (state != null && book.state != state) return false;
    if (notFinished && book.state == .finished) return false;
    if (minHours != null && hours < minHours!) return false;
    if (maxHours != null && hours > maxHours!) return false;
    if (genres.isNotEmpty &&
        !genres.any(
          (g) => book.genres.any((b) => b.toLowerCase() == g.toLowerCase()),
        )) {
      return false;
    }
    return words.every((w) => _weight(book, w) > 0);
  }

  /// The books that fit, those that have the words in their title first.
  List<BookInfo> search(List<BookInfo> books) {
    final weights = {
      for (final book in books)
        if (matches(book))
          book: words.fold(0, (sum, word) => sum + _weight(book, word)),
    };
    return weights.keys.toList()..sort((a, b) {
      final better = weights[b]!.compareTo(weights[a]!);
      return better != 0 ? better : a.title.compareTo(b.title);
    });
  }

  static int _weight(BookInfo book, String word) {
    // "dragons" finds "dragon", and "war" does not find "toward".
    final stem = word.length > 3 && word.endsWith('s') && !word.endsWith('ss')
        ? word.substring(0, word.length - 1)
        : word;
    final start = RegExp(
      r'(^|[^\p{L}\p{N}])' + RegExp.escape(stem),
      unicode: true,
    );
    bool has(String text) =>
        start.hasMatch(text.toLowerCase().replaceAll(_apostrophes, ''));
    if (has(book.title)) return 4;
    if (has(book.author) || has(book.series ?? '')) return 3;
    if (has(book.narrator)) return 2;
    return has(book.description) || book.genres.any(has) ? 1 : 0;
  }

  static SmartQuery parse(String input, List<String> genres) {
    var text = ' ${input.toLowerCase().replaceAll(_apostrophes, '')} ';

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
    final notFinished = take(r'\b(not|havent|never) (yet )?finished\b');
    if (take(
          r'\b(not|havent|never) (yet )?(started|read|listened|heard|tried|touched)( to)?\b',
        ) ||
        take(r'\bunread\b') ||
        take(r'\bnew to me\b')) {
      state = .notStarted;
    } else if (take(r'\b(in the middle of|in progress|started)\b')) {
      state = .inProgress;
    } else if (take(r'\bfinished\b')) {
      state = .finished;
    }

    final wanted = [
      // "Science Fiction" before "Fiction", which is a part of it.
      for (final genre in [
        ...genres,
      ]..sort((a, b) => b.length.compareTo(a.length)))
        if (take('\\b${RegExp.escape(genre.toLowerCase())}\\b')) genre,
    ];

    return SmartQuery(
      genres: wanted,
      state: state,
      notFinished: notFinished,
      minHours: minHours,
      maxHours: maxHours,
      words: _words(text),
    );
  }

  static List<String> _words(String text) => [
    for (final word in text.split(RegExp(r'[^\p{L}\p{N}]+', unicode: true)))
      if (word.length > 1 && !_filler.contains(word)) word,
  ];

  /// Books with all words of [input] in their title, when it has at least two.
  static List<BookInfo> titled(String input, List<BookInfo> books) {
    final words = _words(input.toLowerCase().replaceAll(_apostrophes, ''));
    if (words.length < 2) return const [];
    return [
      for (final book in books)
        if (words.every((w) => _weight(book, w) == 4)) book,
    ];
  }

  /// Length and state are not asked for: a small model gets those wrong, and
  /// [parse] knows the ways to say them.
  static AiPrompt prompt(String input, List<String> genres) => AiPrompt(
    'Sort the wish of an audiobook listener into JSON: '
    '{"genres":[],"words":[]}. genres: only from this list, those that suit '
    'the wish: ${genreList(genres)}. words: names or subjects copied from the '
    'wish, without the genres. Answer with JSON only.',
    cut(input, 300),
    most: 80,
  );

  /// Reads a model's answer. Values that are not in [genres] or [input] are
  /// dropped, so a model cannot make up what was asked. Null when it adds
  /// nothing to search with.
  static SmartQuery? fromModel(
    String answer, {
    required String input,
    required List<String> genres,
  }) {
    final json = jsonIn(answer);
    if (json == null) return null;

    final plain = parse(input, genres);
    List<String> strings(Object? value) => value is List
        ? [for (final v in value.whereType<String>()) v.toLowerCase().trim()]
        : const [];
    final named = {
      ...strings(json['genres']),
      ...plain.genres.map((g) => g.toLowerCase()),
    };
    final query = SmartQuery(
      genres: [
        for (final genre in genres)
          if (named.contains(genre.toLowerCase())) genre,
      ],
      state: plain.state,
      notFinished: plain.notFinished,
      minHours: plain.minHours,
      maxHours: plain.maxHours,
      words: [
        for (final word in strings(json['words']))
          for (final part in word.replaceAll(_apostrophes, '').split(' '))
            if (plain.words.contains(part)) part,
      ],
    );
    return query.genres.isEmpty && query.words.isEmpty ? null : query;
  }
}
