import 'package:zaudio/features/ai/logic/ai_reader.dart';
import 'package:zaudio/features/ai/logic/book_info.dart';
import 'package:zaudio/features/ai/logic/text.dart';

/// Asks which of the library's own genres fit a book that has none.
AiPrompt genrePrompt(BookInfo book, List<String> genres) => AiPrompt(
  'Pick the one to three genres that fit the book. Choose only from this '
      'list: ${genreList(genres)}. Answer with JSON only: {"genres":[]}',
  'Title: ${cut(book.title, 150)}\nAuthor: ${cut(book.author, 100)}\n'
      'About: ${cut(book.description, 600)}',
  most: 60,
);

/// Genres that the library already has; anything else the model says is
/// dropped. Null when nothing is left.
List<String>? genresFrom(String answer, List<String> genres) {
  final said = jsonIn(answer)?['genres'];
  if (said is! List) return null;
  final named = {for (final g in said.whereType<String>()) g.toLowerCase()};
  final known = genres.where((g) => named.contains(g.toLowerCase()));
  return known.isEmpty ? null : known.take(3).toList();
}
