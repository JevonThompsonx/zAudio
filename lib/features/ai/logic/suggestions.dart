import 'dart:math';

import 'package:zaudio/features/ai/logic/book_info.dart';
import 'package:zaudio/shared/helpers/extensions.dart';

enum PickReason { nextInSeries, sameAuthor, sameGenre }

class Pick {
  const new(this.book, this.reason, this.detail);

  final BookInfo book;
  final PickReason reason;

  /// The series, author or genre behind the pick.
  final String detail;
}

/// Unstarted books that follow from what was finished. No model: the reason
/// shown is the rule that picked the book.
List<Pick> whatNext(List<BookInfo> books, {int limit = 20}) {
  final finished = books.where((b) => b.state == .finished).toList();
  if (finished.isEmpty) return const [];
  final unstarted = books.where((b) => b.state == .notStarted).toList()
    ..sort((a, b) => a.title.compareTo(b.title));

  final picks = <String, Pick>{};
  void add(BookInfo book, PickReason reason, String detail) =>
      picks.putIfAbsent(book.id, () => Pick(book, reason, detail));

  final bySeries = <String, List<BookInfo>>{};
  for (final book in books) {
    if (book.series case final series? when book.sequence != null) {
      bySeries.putIfAbsent(series, () => []).add(book);
    }
  }
  for (final series in {for (final b in finished) ?b.series}) {
    final parts = bySeries[series] ?? const [];
    // In the middle of the series already: finishing that comes first.
    if (parts.any((b) => b.state == .inProgress)) continue;
    final last = parts
        .where((b) => b.state == .finished)
        .fold(double.negativeInfinity, (m, b) => max(m, b.sequence!));
    final left = parts.where((b) => b.state == .notStarted).toList()
      ..sort((a, b) => a.sequence!.compareTo(b.sequence!));
    // The one after the last finished, or an earlier one that was left out.
    final next =
        left.firstWhereOrNull((b) => b.sequence! > last) ?? left.firstOrNull;
    if (next != null) add(next, .nextInSeries, series);
  }
  // Later books of a series wait for the earlier ones.
  final waiting = unstarted.where((b) => b.series == null).toList();

  final authors = {for (final b in finished) b.author}..remove('');
  for (final book in waiting) {
    if (authors.contains(book.author)) add(book, .sameAuthor, book.author);
  }

  final counts = <String, int>{};
  for (final genre in finished.expand((b) => b.genres)) {
    counts[genre] = (counts[genre] ?? 0) + 1;
  }
  final liked = counts.keys.toList()
    ..sort((a, b) => counts[b]!.compareTo(counts[a]!));
  for (final genre in liked) {
    for (final book in waiting) {
      if (book.genres.contains(genre)) add(book, .sameGenre, genre);
    }
  }

  return picks.values.take(limit).toList();
}
