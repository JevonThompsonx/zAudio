part of 'assistant_screen.dart';

class _CleanupTab extends ConsumerWidget {
  const new();

  Future<void> _rename(BuildContext context, WidgetRef ref, Issue issue) async {
    final messenger = ScaffoldMessenger.of(context);
    final container = ProviderScope.containerOf(context, listen: false);
    try {
      final user = await ref.read(authenticatedUserProvider.future);
      await ref
          .read(itemRepositoryProvider(user))
          .updateMetadata(
            issue.book.id,
            parameters: UpdateItemMediaReqParams.book(
              metadata: UpdateMediaMetadataReqParams.book(
                title: issue.betterTitle,
              ),
            ),
          );
      refreshLibraryLists(container);
      container.invalidate(assistantBooksProvider);
      messenger.showAppSnackBar(l10n.success);
    } catch (_) {
      messenger.showAppSnackBar(l10n.failed, isError: true);
    }
  }

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final canUpdate = ref.watch(canUserUpdateProvider).value ?? false;
    return _Books((books) {
      final issues = findIssues(books);
      if (issues.isEmpty) return _Hint(l10n.nothingToClean);
      return ListView.builder(
        itemCount: issues.length,
        itemBuilder: (context, i) {
          final issue = issues[i];
          return Card(
            margin: const .symmetric(horizontal: 12, vertical: 4),
            child: ListTile(
              title: Text(issue.book.title),
              subtitle: Text(
                [
                  if (issue.betterTitle != null)
                    l10n.renameTo(issue.betterTitle!),
                  if (issue.missing.isNotEmpty)
                    l10n.missingFields(
                      issue.missing.map((m) => m.label).join(', '),
                    ),
                ].join('\n'),
              ),
              // A change happens only when the owner taps it.
              trailing: canUpdate && issue.betterTitle != null
                  ? IconButton(
                      tooltip: l10n.renameTo(issue.betterTitle!),
                      icon: const Icon(Icons.check),
                      onPressed: () => _rename(context, ref, issue),
                    )
                  : null,
              // The editor matches online and changes the rest.
              onTap: () => context.push(
                canUpdate
                    ? AppRoute.editMetadata.withId(issue.book.id)
                    : AppRoute.itemDetail.withId(issue.book.id),
              ),
            ),
          );
        },
      );
    });
  }
}

extension on Missing {
  String get label => switch (this) {
    .author => l10n.author,
    .cover => l10n.cover,
    .description => l10n.description,
    .genres => l10n.genres,
  };
}
