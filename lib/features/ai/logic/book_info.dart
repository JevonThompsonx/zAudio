import 'package:zaudio/api/abs/abs_api.dart';

enum ReadState { notStarted, inProgress, finished }

/// The few facts about a book that the assistant works with.
class BookInfo {
  const new({
    required this.id,
    required this.title,
    required this.author,
    required this.series,
    required this.sequence,
    required this.genres,
    required this.narrator,
    required this.description,
    required this.duration,
    required this.hasCover,
    required this.state,
  });

  final String id;
  final String title;
  final String author;
  final String? series;
  final double? sequence;
  final List<String> genres;
  final String narrator;
  final String description;
  final Duration duration;
  final bool hasCover;
  final ReadState state;

  /// Null for podcasts.
  static BookInfo? of(LibraryItem item, MediaProgress? progress) {
    final media = item.media;
    if (media is! BookMedia) return null;
    final meta = media.metadata;
    if (meta is! BookMetadata) return null;

    // The list answer of the server names series as "Name #2, Other #1".
    final first = (meta.seriesName ?? '').split(', ').first;
    final mark = first.lastIndexOf(' #');

    return BookInfo(
      id: item.id,
      title: meta.title ?? '',
      author: meta.authorName ?? '',
      series: first.isEmpty
          ? null
          : mark < 0
          ? first
          : first.substring(0, mark),
      sequence: mark < 0 ? null : double.tryParse(first.substring(mark + 2)),
      genres: meta.genres,
      narrator: meta.narratorName ?? '',
      description: meta.descriptionPlain ?? meta.description ?? '',
      duration: media.duration ?? Duration.zero,
      hasCover: media.coverPath != null,
      state: progress?.isFinished == true
          ? .finished
          : (progress?.progress ?? 0) > 0
          ? .inProgress
          : .notStarted,
    );
  }
}
