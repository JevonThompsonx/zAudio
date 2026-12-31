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

/// A title before and after.
typedef Rename = ({String id, String from, String to});

extension Undo on Rename {
  Rename get undone => (id: id, from: to, to: from);
}

/// Changes titles one after the other and returns those that worked, so that
/// exactly these can be undone.
Future<List<Rename>> renameAll(
  List<Rename> renames,
  Future<void> Function(String id, String title) change,
) async {
  final done = <Rename>[];
  for (final rename in renames) {
    try {
      await change(rename.id, rename.to);
      done.add(rename);
    } catch (_) {
      // The others may still work; the caller compares the numbers.
    }
  }
  return done;
}

/// Books that are there more than once, by title and author.
List<List<BookInfo>> findDuplicates(List<BookInfo> books) {
  String plain(String text) => text.toLowerCase().replaceAll(
    RegExp(r'[^\p{L}\p{N}]+', unicode: true),
    '',
  );
  final same = <String, List<BookInfo>>{};
  for (final book in books) {
    final title = plain(tidyTitle(book.title) ?? book.title);
    if (title.isEmpty) continue;
    same.putIfAbsent('$title|${plain(book.author)}', () => []).add(book);
  }
  return same.values.where((group) => group.length > 1).toList();
}
