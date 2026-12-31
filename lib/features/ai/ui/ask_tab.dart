part of 'assistant_screen.dart';

class _AskTab extends ConsumerStatefulWidget {
  const new();

  @override
  ConsumerState<_AskTab> createState() => _AskTabState();
}

class _AskTabState extends ConsumerState<_AskTab>
    with AutomaticKeepAliveClientMixin {
  final _wish = TextEditingController();
  AskAnswer? _answer;
  CancelToken? _asking;

  @override
  bool get wantKeepAlive => true;

  @override
  void dispose() {
    _asking?.cancel();
    _wish.dispose();
    super.dispose();
  }

  void _clear() {
    _asking?.cancel();
    setState(() {
      _wish.clear();
      _answer = null;
      _asking = null;
    });
  }

  /// Rules answer at once. A model is asked when they find nothing, or when
  /// the owner wants it to.
  void _ask(List<BookInfo> books, {bool model = false}) {
    final input = _wish.text;
    if (input.trim().isEmpty) return;
    _asking?.cancel();
    final answer = answerWithRules(input, books);
    final exact = answer.books.isNotEmpty && !answer.closest;
    setState(() {
      _asking = null;
      _answer = answer;
    });
    if (model || !exact) unawaited(_askModel(input, books));
  }

  Future<void> _askModel(String input, List<BookInfo> books) async {
    final cancel = CancelToken();
    setState(() => _asking = cancel);
    // Only the latest wish may change the screen.
    bool latest() => mounted && _asking == cancel;
    try {
      final reader = await ref.read(aiReaderProvider.future);
      if (!latest()) return;
      final answer = await askModel(input, books, reader, cancel: cancel);
      if (latest()) setState(() => _answer = answer);
    } on AiCancelled {
      return;
    } catch (_) {
      // For example a key store that Android cannot open. The rules' answer
      // stays.
      if (latest()) {
        setState(
          () => _answer = AskAnswer(
            _answer?.books ?? const [],
            closest: _answer?.closest ?? false,
            failure: l10n.serverNotReadable,
          ),
        );
      }
    } finally {
      if (latest()) setState(() => _asking = null);
    }
  }

  @override
  Widget build(BuildContext context) {
    super.build(context);
    return _Books((books) {
      final answer = _answer;
      return Column(
        children: [
          Padding(
            padding: const .fromLTRB(16, 16, 16, 8),
            child: TextField(
              controller: _wish,
              textInputAction: .search,
              decoration: InputDecoration(
                hintText: l10n.askHint,
                labelText: l10n.askLibrary,
                prefixIcon: const Icon(Icons.search),
                suffixIcon: answer == null
                    ? null
                    : IconButton(
                        tooltip: l10n.clearSearch,
                        icon: const Icon(Icons.close),
                        onPressed: _clear,
                      ),
              ),
              onSubmitted: (_) => _ask(books),
            ),
          ),
          if (_asking != null) const LinearProgressIndicator(),
          Expanded(
            child: answer == null ? _examples(books) : _results(answer, books),
          ),
        ],
      );
    });
  }

  Widget _examples(List<BookInfo> books) {
    final genre = genresByCount(books).firstOrNull;
    return ListView(
      padding: const .symmetric(horizontal: 16),
      children: [
        Wrap(
          spacing: 8,
          children: [
            for (final example in [
              l10n.askExampleShort,
              if (genre != null) l10n.askExampleGenre(genre),
              l10n.askExampleStarted,
              l10n.askExampleLong,
            ])
              ActionChip(
                label: Text(example),
                onPressed: () {
                  _wish.text = example;
                  _ask(books);
                },
              ),
          ],
        ),
      ],
    );
  }

  Widget _results(AskAnswer answer, List<BookInfo> books) {
    final ready = ref.watch(aiReadyProvider);
    final media = ref.watch(serviceProvider(.zmedia)).value != null;
    final idle = _asking == null;
    return ListView(
      children: [
        Padding(
          padding: const .symmetric(horizontal: 16),
          child: Semantics(
            liveRegion: true,
            child: _Source(
              answer.tier,
              text: [
                l10n.nBooksFound(answer.books.length),
                switch (answer.tier) {
                  null => l10n.readByRules,
                  .phone => l10n.readOnPhone,
                  .server => l10n.readOnServer,
                },
              ].join(' · '),
            ),
          ),
        ),
        if (answer.failure case final failure?)
          Padding(
            padding: const .symmetric(horizontal: 16, vertical: 4),
            child: Text(
              failure,
              style: TextStyle(color: Theme.of(context).colorScheme.error),
            ),
          ),
        if (idle && answer.closest)
          Padding(
            padding: const .symmetric(horizontal: 16, vertical: 4),
            child: Text(l10n.closestFits),
          ),
        if (idle && answer.books.isEmpty) _Hint(l10n.nothingFound),
        for (final book in answer.books) _BookTile(book),
        if (idle)
          Padding(
            padding: const .all(16),
            child: Wrap(
              spacing: 8,
              runSpacing: 8,
              alignment: .center,
              children: [
                if (ready && answer.tier == null)
                  OutlinedButton.icon(
                    icon: const Icon(Icons.auto_awesome_outlined),
                    label: Text(l10n.askModel),
                    onPressed: () => _ask(books, model: true),
                  ),
                if (!ready && answer.books.isEmpty)
                  OutlinedButton(
                    onPressed: () => context.push(AppRoute.servers.path),
                    child: Text(l10n.setUpAi),
                  ),
                if (media)
                  OutlinedButton.icon(
                    icon: const Icon(Icons.add),
                    label: Text(l10n.requestInstead),
                    onPressed: () {
                      ref.read(_wantedProvider.notifier).set(_wish.text);
                      DefaultTabController.of(context).animateTo(3);
                    },
                  ),
              ],
            ),
          ),
      ],
    );
  }
}
