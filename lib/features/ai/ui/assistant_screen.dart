import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';
import 'package:zaudio/api/abs/abs_api.dart';
import 'package:zaudio/app/config/router.dart';
import 'package:zaudio/app/init.dart';
import 'package:zaudio/app/providers/authenticated_user_provider.dart';
import 'package:zaudio/app/providers/repository_providers.dart';
import 'package:zaudio/app/providers/user_provider.dart';
import 'package:zaudio/features/ai/logic/assistant_providers.dart';
import 'package:zaudio/features/ai/logic/book_info.dart';
import 'package:zaudio/features/ai/logic/cleanup.dart';
import 'package:zaudio/features/ai/logic/services.dart';
import 'package:zaudio/features/ai/logic/smart_query.dart';
import 'package:zaudio/features/ai/logic/suggestions.dart';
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
            icon: const Icon(Icons.dns_outlined),
            onPressed: () => context.push(AppRoute.servers.path),
          ),
        ],
        bottom: TabBar(
          isScrollable: true,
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
        loading: () => const Center(child: CircularProgressIndicator()),
        error: (_, _) => ErrorRetryWidget(
          l10n.failed,
          onRetry: () => ref.invalidate(assistantBooksProvider),
        ),
        data: builder,
      );
}

class _BookTile extends StatelessWidget {
  const new(this.book, {this.note});

  final BookInfo book;
  final String? note;

  @override
  Widget build(BuildContext context) => ListTile(
    title: Text(book.title),
    subtitle: Text(
      [
        book.author,
        '${(book.duration.inMinutes / 60).toStringAsFixed(1)} h',
        ?note,
      ].where((t) => t.isNotEmpty).join(' · '),
    ),
    onTap: () => context.push(AppRoute.itemDetail.withId(book.id)),
  );
}

class _Hint extends StatelessWidget {
  const new(this.text);

  final String text;

  @override
  Widget build(BuildContext context) => Center(
    child: Padding(
      padding: const .all(32),
      child: Text(text, textAlign: .center),
    ),
  );
}
