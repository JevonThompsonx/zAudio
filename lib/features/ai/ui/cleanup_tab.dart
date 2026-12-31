part of 'assistant_screen.dart';

enum _Show { all, titles, author, cover, description, genres, duplicates }

class _CleanupTab extends ConsumerStatefulWidget {
  const new();

  @override
  ConsumerState<_CleanupTab> createState() => _CleanupTabState();
}

class _CleanupTabState extends ConsumerState<_CleanupTab>
    with AutomaticKeepAliveClientMixin {
  var _show = _Show.all;
  var _busy = false;

  @override
  bool get wantKeepAlive => true;

  bool _matches(Issue issue, _Show show) => switch (show) {
    .all => true,
    .titles => issue.betterTitle != null,
    .author => issue.missing.contains(Missing.author),
    .cover => issue.missing.contains(Missing.cover),
    .description => issue.missing.contains(Missing.description),
    .genres => issue.missing.contains(Missing.genres),
    .duplicates => false,
  };

  /// Goes on, and can be undone, after the owner leaves this screen. So it
  /// works with [container] and not with `ref`.
  Future<void> _rename(
    ProviderContainer container,
    ScaffoldMessengerState messenger,
    List<Rename> renames, {
    bool undo = false,
  }) async {
    if (mounted) setState(() => _busy = true);
    final done = await renameAll(
      renames,
      (id, title) => _update(container, id, .book(title: title)),
    );
    refreshLibraryLists(container);
    if (mounted) setState(() => _busy = false);
    if (!messenger.mounted) return;
    messenger.showSnackBar(
      SnackBar(
        content: Text(l10n.renamedOf(done.length, renames.length)),
        duration: const Duration(seconds: 8),
        persist: false,
        action: undo || done.isEmpty
            ? null
            : SnackBarAction(
                label: l10n.undo,
                onPressed: () => _rename(container, messenger, [
                  for (final r in done) r.undone,
                ], undo: true),
              ),
      ),
    );
  }

  Future<void> _renameMany(List<Rename> renames) async {
    final ok = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        title: Text(l10n.tidyTitles(renames.length)),
        content: SizedBox(
          width: double.maxFinite,
          child: ListView(
            shrinkWrap: true,
            children: [
              Text(l10n.tidyTitlesNote),
              for (final rename in renames)
                ListTile(
                  contentPadding: .zero,
                  title: Text(rename.to),
                  subtitle: Text(rename.from),
                ),
            ],
          ),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.of(context).pop(),
            child: Text(l10n.cancel),
          ),
          FilledButton(
            onPressed: () => Navigator.of(context).pop(true),
            child: Text(l10n.tidyTitles(renames.length)),
          ),
        ],
      ),
    );
    if (ok == true && mounted) {
      await _rename(
        ProviderScope.containerOf(context, listen: false),
        ScaffoldMessenger.of(context),
        renames,
      );
    }
  }

  Future<void> _suggestGenres(BookInfo book, List<String> genres) async {
    final messenger = ScaffoldMessenger.of(context);
    final container = ProviderScope.containerOf(context, listen: false);
    final chosen = await showDialog<List<String>>(
      context: context,
      builder: (_) => _GenreDialog(book, genres),
    );
    if (chosen == null || chosen.isEmpty || !mounted) return;
    setState(() => _busy = true);
    try {
      await _update(container, book.id, .book(genres: chosen));
      refreshLibraryLists(container);
      messenger.showAppSnackBar(l10n.success);
    } catch (_) {
      messenger.showAppSnackBar(l10n.failed, isError: true);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    super.build(context);
    final canUpdate =
        !_busy && (ref.watch(canUserUpdateProvider).value ?? false);
    final ready = ref.watch(aiReadyProvider);
    return _Books((books) {
      final issues = findIssues(books);
      final duplicates = findDuplicates(books);
      final genres = genresByCount(books);
      if (issues.isEmpty && duplicates.isEmpty) {
        return _Hint(l10n.nothingToClean);
      }
      int count(_Show show) => show == .duplicates
          ? duplicates.length
          : issues.where((i) => _matches(i, show)).length;
      // What was chosen may be fixed by now.
      final show = count(_show) == 0 ? _Show.all : _show;
      final shown = issues.where((i) => _matches(i, show)).toList();
      final renames = <Rename>[
        for (final issue in issues)
          if (issue.betterTitle case final better?)
            (id: issue.book.id, from: issue.book.title, to: better),
      ];
      return Column(
        children: [
          SingleChildScrollView(
            scrollDirection: .horizontal,
            padding: const .symmetric(horizontal: 12, vertical: 8),
            child: Row(
              spacing: 8,
              children: [
                for (final option in _Show.values)
                  if (count(option) > 0)
                    ChoiceChip(
                      label: Text('${option.label} (${count(option)})'),
                      selected: option == show,
                      onSelected: (_) => setState(() => _show = option),
                    ),
              ],
            ),
          ),
          if (_busy) const LinearProgressIndicator(),
          if (canUpdate && show == .titles && renames.length > 1)
            Padding(
              padding: const .symmetric(horizontal: 16, vertical: 4),
              child: FilledButton.icon(
                icon: const Icon(Icons.auto_fix_high),
                label: Text(l10n.tidyTitles(renames.length)),
                onPressed: () => _renameMany(renames),
              ),
            ),
          Expanded(
            child: show == .duplicates
                ? ListView(
                    children: [
                      for (final group in duplicates)
                        Card(
                          margin: const .symmetric(horizontal: 12, vertical: 4),
                          child: Column(
                            children: [
                              Padding(
                                padding: const .fromLTRB(16, 12, 16, 0),
                                child: Text(l10n.possibleDuplicate),
                              ),
                              for (final book in group) _BookTile(book),
                            ],
                          ),
                        ),
                    ],
                  )
                : ListView.builder(
                    itemCount: shown.length,
                    itemBuilder: (context, i) => _IssueCard(
                      shown[i],
                      canUpdate: canUpdate,
                      onRename: (rename) => _rename(
                        ProviderScope.containerOf(context, listen: false),
                        ScaffoldMessenger.of(context),
                        [rename],
                      ),
                      onSuggest: ready && genres.isNotEmpty
                          ? () => _suggestGenres(shown[i].book, genres)
                          : null,
                    ),
                  ),
          ),
        ],
      );
    });
  }
}

Future<void> _update(
  ProviderContainer container,
  String id,
  UpdateMediaMetadataReqParams metadata,
) async {
  final user = await container.read(authenticatedUserProvider.future);
  await container
      .read(itemRepositoryProvider(user))
      .updateMetadata(
        id,
        parameters: UpdateItemMediaReqParams.book(metadata: metadata),
      );
}

class _IssueCard extends StatelessWidget {
  const new(
    this.issue, {
    required this.canUpdate,
    required this.onRename,
    required this.onSuggest,
  });

  final Issue issue;
  final bool canUpdate;
  final void Function(Rename rename) onRename;
  final VoidCallback? onSuggest;

  @override
  Widget build(BuildContext context) {
    final book = issue.book;
    final better = issue.betterTitle;
    // Without a description a model would have to guess from the title.
    final suggest =
        issue.missing.contains(Missing.genres) && book.description.isNotEmpty
        ? onSuggest
        : null;
    return Card(
      margin: const .symmetric(horizontal: 12, vertical: 4),
      clipBehavior: .antiAlias,
      child: Column(
        crossAxisAlignment: .stretch,
        children: [
          ListTile(
            leading: _Cover(book),
            title: Text(book.title),
            subtitle: issue.missing.isEmpty
                ? null
                : Text(
                    l10n.missingFields(
                      issue.missing.map((m) => m.label).join(', '),
                    ),
                  ),
            trailing: const Icon(Icons.chevron_right),
            // The editor matches online and changes the rest.
            onTap: () async {
              final container = ProviderScope.containerOf(
                context,
                listen: false,
              );
              await context.push(
                canUpdate
                    ? AppRoute.editMetadata.withId(book.id)
                    : AppRoute.itemDetail.withId(book.id),
              );
              // What is offered here must not undo what was just edited.
              container.invalidate(assistantItemsProvider);
            },
          ),
          // A change happens only when the owner taps it.
          if (canUpdate && (better != null || suggest != null))
            Padding(
              padding: const .fromLTRB(12, 0, 12, 8),
              child: Wrap(
                spacing: 8,
                children: [
                  if (better != null)
                    TextButton.icon(
                      icon: const Icon(Icons.auto_fix_high),
                      label: Text(l10n.renameTo(better)),
                      onPressed: () =>
                          onRename((id: book.id, from: book.title, to: better)),
                    ),
                  if (suggest != null)
                    TextButton.icon(
                      icon: const Icon(Icons.auto_awesome_outlined),
                      label: Text(l10n.suggestGenres),
                      onPressed: suggest,
                    ),
                ],
              ),
            ),
        ],
      ),
    );
  }
}

/// Shows what a model suggests; nothing changes before the owner agrees.
class _GenreDialog extends ConsumerStatefulWidget {
  const new(this.book, this.genres);

  final BookInfo book;
  final List<String> genres;

  @override
  ConsumerState<_GenreDialog> createState() => _GenreDialogState();
}

class _GenreDialogState extends ConsumerState<_GenreDialog> {
  final _cancel = CancelToken();
  late final Future<TierResult<List<String>>> _answer = _ask();
  final _chosen = <String>{};

  Future<TierResult<List<String>>> _ask() async {
    final reader = await ref.read(aiReaderProvider.future);
    final result = await reader.read(
      genrePrompt(widget.book, widget.genres),
      (answer) => genresFrom(answer, widget.genres),
      cancel: _cancel,
    );
    _chosen.addAll(result.value);
    return result;
  }

  @override
  void dispose() {
    _cancel.cancel();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => FutureBuilder(
    future: _answer,
    builder: (context, snapshot) {
      final result = snapshot.data;
      return AlertDialog(
        title: Text(widget.book.title),
        content: snapshot.hasError
            ? Text('${snapshot.error}')
            : result == null
            ? LinearProgressIndicator(semanticsLabel: l10n.suggestGenres)
            : Column(
                mainAxisSize: .min,
                crossAxisAlignment: .start,
                spacing: 8,
                children: [
                  _Source(result.tier, text: l10n.suggestGenresNote),
                  Wrap(
                    spacing: 8,
                    children: [
                      for (final genre in result.value)
                        FilterChip(
                          label: Text(genre),
                          selected: _chosen.contains(genre),
                          onSelected: (on) => setState(
                            () =>
                                on ? _chosen.add(genre) : _chosen.remove(genre),
                          ),
                        ),
                    ],
                  ),
                ],
              ),
        actions: [
          TextButton(
            onPressed: () => Navigator.of(context).pop(),
            child: Text(l10n.cancel),
          ),
          FilledButton(
            onPressed: _chosen.isEmpty
                ? null
                : () => Navigator.of(context).pop(_chosen.toList()),
            child: Text(l10n.save),
          ),
        ],
      );
    },
  );
}

extension on _Show {
  String get label => switch (this) {
    .all => l10n.all,
    .titles => l10n.filterTitles,
    .author => l10n.author,
    .cover => l10n.cover,
    .description => l10n.description,
    .genres => l10n.genres,
    .duplicates => l10n.filterDuplicates,
  };
}

extension on Missing {
  String get label => switch (this) {
    .author => l10n.author,
    .cover => l10n.cover,
    .description => l10n.description,
    .genres => l10n.genres,
  };
}
