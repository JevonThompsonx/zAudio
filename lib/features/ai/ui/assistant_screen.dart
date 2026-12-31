import 'dart:async';
import 'dart:math';

import 'package:dio/dio.dart' show CancelToken;
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';
import 'package:zaudio/api/abs/abs_api.dart';
import 'package:zaudio/app/config/constants.dart';
import 'package:zaudio/app/config/router.dart';
import 'package:zaudio/app/init.dart';
import 'package:zaudio/app/providers/authenticated_user_provider.dart';
import 'package:zaudio/app/providers/repository_providers.dart';
import 'package:zaudio/app/providers/user_provider.dart';
import 'package:zaudio/features/ai/logic/ai_reader.dart';
import 'package:zaudio/features/ai/logic/ask.dart';
import 'package:zaudio/features/ai/logic/assistant_providers.dart';
import 'package:zaudio/features/ai/logic/book_info.dart';
import 'package:zaudio/features/ai/logic/cleanup.dart';
import 'package:zaudio/features/ai/logic/genre_hint.dart';
import 'package:zaudio/features/ai/logic/services.dart';
import 'package:zaudio/features/ai/logic/suggestions.dart';
import 'package:zaudio/features/ai/logic/tiers.dart';
import 'package:zaudio/features/library/ui/image_widget.dart';
import 'package:zaudio/features/library/ui/more_options_widget.dart';
import 'package:zaudio/features/manage/logic/refresh_library.dart';
import 'package:zaudio/shared/helpers/extensions.dart';
import 'package:zaudio/shared/widgets/error_retry.dart';

part 'ask_tab.dart';
part 'cleanup_tab.dart';
part 'request_tab.dart';
part 'what_next_tab.dart';

class AssistantScreen extends StatelessWidget {
  const new({super.key});

  @override
  Widget build(BuildContext context) => DefaultTabController(
    length: 4,
    child: Scaffold(
      appBar: AppBar(
        title: Text(l10n.assistant),
        actions: [
          IconButton(
            tooltip: l10n.homeServers,
            icon: const Icon(Icons.tune),
            onPressed: () => context.push(AppRoute.servers.path),
          ),
        ],
        bottom: TabBar(
          isScrollable: true,
          tabAlignment: .center,
          tabs: [
            Tab(text: l10n.askLibrary),
            Tab(text: l10n.whatNext),
            Tab(text: l10n.cleanUp),
            Tab(text: l10n.request),
          ],
        ),
      ),
      body: const TabBarView(
        children: [_AskTab(), _WhatNextTab(), _CleanupTab(), _RequestTab()],
      ),
    ),
  );
}

/// Loading, failed and ready look of everything that needs the book list.
class _Books extends ConsumerWidget {
  const new(this.builder);

  final Widget Function(List<BookInfo> books) builder;

  @override
  Widget build(BuildContext context, WidgetRef ref) => ref
      .watch(assistantBooksProvider)
      .when(
        // The progress of what plays changes every few seconds. The list must
        // not blink or lose its place for that.
        skipLoadingOnReload: true,
        loading: () => const Center(child: CircularProgressIndicator()),
        error: (_, _) => ErrorRetryWidget(
          l10n.failed,
          onRetry: () => ref
            ..invalidate(assistantItemsProvider)
            ..invalidate(assistantBooksProvider),
        ),
        data: (books) =>
            books.isEmpty ? _Hint(l10n.noBooksHere) : builder(books),
      );
}

class _Cover extends StatelessWidget {
  const new(this.book);

  final BookInfo book;

  @override
  Widget build(BuildContext context) => ExcludeSemantics(
    child: SizedBox.square(
      dimension: 48,
      child: ClipRRect(
        borderRadius: .circular(kRadiusSm),
        child: book.hasCover
            ? ImageWidget(id: book.id, type: .item, inList: true)
            : ColoredBox(
                color: Theme.of(context).colorScheme.surfaceContainerHighest,
                child: const Icon(Icons.menu_book_outlined),
              ),
      ),
    ),
  );
}

class _BookTile extends StatelessWidget {
  const new(this.book, {this.note});

  final BookInfo book;
  final String? note;

  @override
  Widget build(BuildContext context) => ListTile(
    leading: _Cover(book),
    title: Text(book.title, maxLines: 2, overflow: .ellipsis),
    subtitle: Text(
      [
        [
          book.author,
          book.duration.toReadableDuration(),
        ].where((t) => t.isNotEmpty).join(' · '),
        ?note,
      ].join('\n'),
    ),
    trailing: switch (book.state) {
      .finished => Icon(
        Icons.check_circle_outline,
        semanticLabel: l10n.finished,
      ),
      .inProgress => Icon(Icons.timelapse, semanticLabel: l10n.inProgress),
      .notStarted => null,
    },
    onTap: () => context.push(AppRoute.itemDetail.withId(book.id)),
    onLongPress: () => showMoreItemOptionsSheet(context, itemId: book.id),
  );
}

/// Says who gave an answer. A model's work always carries the spark.
class _Source extends StatelessWidget {
  const new(this.tier, {required this.text});

  final AiTier? tier;
  final String text;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final color = theme.colorScheme.onSurfaceVariant;
    return Row(
      spacing: 8,
      children: [
        Icon(
          switch (tier) {
            null => Icons.rule,
            .phone || .server => Icons.auto_awesome,
          },
          size: 16,
          color: color,
        ),
        Expanded(
          child: Text(
            text,
            style: theme.textTheme.bodySmall?.copyWith(color: color),
          ),
        ),
      ],
    );
  }
}

class _Hint extends StatelessWidget {
  const new(this.text, {this.action});

  final String text;
  final Widget? action;

  @override
  Widget build(BuildContext context) => Center(
    child: Padding(
      padding: const .all(32),
      child: Column(
        mainAxisSize: .min,
        spacing: 16,
        children: [
          Text(text, textAlign: .center),
          ?action,
        ],
      ),
    ),
  );
}
