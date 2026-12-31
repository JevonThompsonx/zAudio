import 'package:dio/dio.dart' show CancelToken;
import 'package:zaudio/features/ai/logic/ai_reader.dart';
import 'package:zaudio/features/ai/logic/book_info.dart';
import 'package:zaudio/features/ai/logic/smart_query.dart';
import 'package:zaudio/features/ai/logic/tiers.dart';

class AskAnswer {
  const new(this.books, {this.closest = false, this.tier, this.failure});

  final List<BookInfo> books;

  /// Nothing fitted every word, so these only fit the genre and the rest.
  final bool closest;

  /// The model that helped to read the wish, or null for plain rules.
  final AiTier? tier;

  /// Why no model could help, when one was asked.
  final String? failure;
}

/// What plain rules make of a wish.
AskAnswer answerWithRules(String input, List<BookInfo> books) {
  // "A Short History" is a title, not a wish for something short.
  final titled = SmartQuery.titled(input, books);
  if (titled.isNotEmpty) return AskAnswer(titled);
  return answerWith(SmartQuery.parse(input, genresByCount(books)), books);
}

AskAnswer answerWith(SmartQuery query, List<BookInfo> books) {
  final found = query.search(books);
  if (found.isNotEmpty || query.words.isEmpty || query.genres.isEmpty) {
    return AskAnswer(found);
  }
  return AskAnswer(query.withoutWords().search(books), closest: true);
}

/// Plain rules read the wish. A model may only add genres that exist and words
/// that were said, and the same rules then do the search.
Future<AskAnswer> askModel(
  String input,
  List<BookInfo> books,
  AiReader reader, {
  CancelToken? cancel,
}) async {
  final genres = genresByCount(books);
  final plain = SmartQuery.parse(input, genres);
  try {
    final result = await reader.read(
      SmartQuery.prompt(input, genres),
      (answer) => SmartQuery.fromModel(answer, input: input, genres: genres),
      cancel: cancel,
    );
    final answer = answerWith(result.value, books);
    return AskAnswer(
      answer.books,
      // A word the model left out was still asked for.
      closest:
          answer.closest || !plain.words.every(result.value.words.contains),
      tier: result.tier,
    );
  } on TiersExhausted catch (e) {
    final answer = answerWithRules(input, books);
    return AskAnswer(
      answer.books,
      closest: answer.closest,
      failure: e.nothingSetUp ? null : '$e',
    );
  }
}

/// The library's genres, the most used first, so that a cut list keeps those.
List<String> genresByCount(List<BookInfo> books) {
  final counts = <String, int>{};
  for (final genre in books.expand((b) => b.genres)) {
    counts[genre] = (counts[genre] ?? 0) + 1;
  }
  return counts.keys.toList()..sort((a, b) {
    final more = counts[b]!.compareTo(counts[a]!);
    return more != 0 ? more : a.compareTo(b);
  });
}
