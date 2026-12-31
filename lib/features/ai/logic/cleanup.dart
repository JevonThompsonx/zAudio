import 'package:zaudio/features/ai/logic/book_info.dart';

enum Missing { author, cover, description, genres }

class Issue {
  const new(this.book, this.missing, this.betterTitle);

  final BookInfo book;
  final List<Missing> missing;
  final String? betterTitle;
}

/// A cleaner title, or null when the title looks fine. Only clear leftovers of
/// file names are removed, so that titles with numbers stay as they are.
String? tidyTitle(String title) {
  var better = title.replaceAll(
    RegExp(r'\s*[(\[](un)?abridged[)\]]', caseSensitive: false),
    '',
  );
  if (better.contains('_')) better = better.replaceAll('_', ' ');
  // A track number starts with a zero: "01 - ".
  better = better.replaceFirst(RegExp(r'^0\d*\s*[-.]\s*'), '');
  better = better.replaceAll(RegExp(r'\s+'), ' ').trim();
  return better.isEmpty || better == title ? null : better;
}

List<Issue> findIssues(List<BookInfo> books) => [
  for (final book in books)
    if (Issue(book, [
          if (book.author.isEmpty) .author,
          if (!book.hasCover) .cover,
          if (book.description.isEmpty) .description,
          if (book.genres.isEmpty) .genres,
        ], tidyTitle(book.title))
        case final issue
        when issue.missing.isNotEmpty || issue.betterTitle != null)
      issue,
];
