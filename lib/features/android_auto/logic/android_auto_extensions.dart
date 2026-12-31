import 'dart:convert';

import 'package:audio_service/audio_service.dart';
import 'package:flutter/foundation.dart';
import 'package:zaudio/api/abs/abs_api.dart';
import 'package:zaudio/app/config/constants.dart';
import 'package:zaudio/app/init.dart';
import 'package:zaudio/app/repositories/item_repository.dart';
import 'package:zaudio/features/downloads/logic/cover_helper.dart';
import 'package:zaudio/shared/helpers/abs_model_extensions.dart';

const _coversAuthority =
    '${kDebugMode ? debugApplicationId : applicationId}.covers';

Uri wrapContentUri(Uri url) {
  final encoded = base64Url
      .encode(utf8.encode(url.toString()))
      .replaceAll('=', '');
  return Uri.parse('content://$_coversAuthority/$encoded');
}

extension LibraryItemAndroidAutoX on LibraryItem {
  Future<MediaItem> toAndroidAutoMediaItem({
    required ItemRepository? repo,
    required CoverHelper helper,
    bool fromDownloads = false,
    Map<String, dynamic>? extras,
  }) async {
    final coverUri = repo?.resolveCoverUri(id);
    final Uri? artUri;
    if (coverUri != null) {
      artUri = wrapContentUri(coverUri);
    } else {
      final coverPath = await helper.coverPathIfExists(id, isPodcast: false);
      artUri = coverPath != null ? wrapContentUri(Uri.file(coverPath)) : null;
    }

    return MediaItem(
      id: '${fromDownloads ? 'dlItem' : 'item'}:$id',
      title: title ?? l10n.noTitle,
      artist: authorName ?? l10n.noAuthor,
      playable: isBook,
      artUri: artUri,
      duration: duration,
      extras: extras,
    );
  }
}

extension PodcastEpisodeAndroidAutoX on PodcastEpisode {
  Future<MediaItem> toAndroidAutoMediaItem({
    required String itemId,
    String? podcastTitle,
    required ItemRepository? repo,
    required CoverHelper helper,
    Map<String, dynamic>? extras,
  }) async {
    final coverUri = repo?.resolveCoverUri(itemId);
    final Uri? artUri;
    if (coverUri != null) {
      artUri = wrapContentUri(coverUri);
    } else {
      final coverPath = await helper.coverPathIfExists(itemId, isPodcast: true);
      artUri = coverPath != null ? wrapContentUri(Uri.file(coverPath)) : null;
    }

    return MediaItem(
      id: 'episode:$itemId:$id',
      title: title ?? l10n.noTitle,
      artist: podcastTitle,
      artUri: artUri,
      duration: duration ?? Duration.zero,
      extras: extras,
    );
  }
}
