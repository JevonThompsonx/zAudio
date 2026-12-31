part of 'assistant_screen.dart';

/// What the Ask tab hands over when the library does not have it.
class _Wanted extends Notifier<String> {
  @override
  String build() => '';

  void set(String text) => state = text.trim();
}

final _wantedProvider = NotifierProvider<_Wanted, String>(_Wanted.new);

class _RequestTab extends ConsumerStatefulWidget {
  const new();

  @override
  ConsumerState<_RequestTab> createState() => _RequestTabState();
}

class _RequestTabState extends ConsumerState<_RequestTab>
    with AutomaticKeepAliveClientMixin {
  final _query = TextEditingController();
  List<FoundBook>? _found;
  final _asked = <String>{};
  var _busy = false;
  String? _error;

  @override
  bool get wantKeepAlive => true;

  @override
  void initState() {
    super.initState();
    _query.text = ref.read(_wantedProvider);
  }

  @override
  void dispose() {
    _query.dispose();
    super.dispose();
  }

  Future<void> _run(Future<void> Function() work) async {
    if (_busy) return;
    setState(() {
      _busy = true;
      _error = null;
    });
    String? error;
    try {
      await work();
    } catch (e) {
      error = '$e';
    }
    if (mounted) {
      setState(() {
        _busy = false;
        _error = error;
      });
    }
  }

  Future<void> _search(ZMedia zmedia) async {
    final query = _query.text.trim();
    if (query.isEmpty) return;
    await _run(() async {
      final found = await zmedia.searchBooks(query);
      if (mounted) setState(() => _found = found);
    });
  }

  Future<void> _request(ZMedia zmedia, FoundBook book) => _run(() async {
    await zmedia.request(book.key);
    if (!mounted) return;
    setState(() => _asked.add(book.key));
    ref.invalidate(_askedBooksProvider);
  });

  @override
  Widget build(BuildContext context) {
    super.build(context);
    ref.listen(_wantedProvider, (_, wanted) {
      setState(() {
        _query.text = wanted;
        _found = null;
      });
    });
    final service = ref.watch(serviceProvider(.zmedia)).value;
    if (service == null) {
      return _Hint(
        l10n.zmediaNotSetUp,
        action: FilledButton(
          onPressed: () => context.push(AppRoute.servers.path),
          child: Text(l10n.setUp),
        ),
      );
    }
    final zmedia = ZMedia(service);
    final found = _found;

    return Column(
      children: [
        Padding(
          padding: const .fromLTRB(16, 16, 16, 8),
          child: TextField(
            controller: _query,
            textInputAction: .search,
            decoration: InputDecoration(
              labelText: l10n.requestHint,
              prefixIcon: const Icon(Icons.search),
              suffixIcon: IconButton(
                tooltip: l10n.search,
                icon: const Icon(Icons.arrow_forward),
                onPressed: _busy ? null : () => _search(zmedia),
              ),
            ),
            onSubmitted: (_) => _search(zmedia),
          ),
        ),
        if (_busy) const LinearProgressIndicator(),
        if (_error case final error?)
          Padding(
            padding: const .symmetric(horizontal: 16, vertical: 4),
            child: Text(
              error,
              style: TextStyle(color: Theme.of(context).colorScheme.error),
            ),
          ),
        Expanded(
          child: found == null
              ? const _AskedBefore()
              : found.isEmpty
              ? _Hint(l10n.nothingFound)
              : ListView(
                  children: [
                    for (final book in found)
                      ListTile(
                        title: Text(book.title),
                        subtitle: Text(
                          book.have ? l10n.alreadyInLibrary : book.by,
                        ),
                        trailing: _asked.contains(book.key)
                            ? Text(l10n.requested)
                            : book.have
                            ? const Icon(Icons.check)
                            : FilledButton.tonal(
                                onPressed: _busy
                                    ? null
                                    : () => _request(zmedia, book),
                                child: Text(l10n.request),
                              ),
                      ),
                  ],
                ),
        ),
      ],
    );
  }
}

final _askedBooksProvider = FutureProvider.autoDispose<List<AskedBook>>((
  ref,
) async {
  final service = await ref.watch(serviceProvider(.zmedia).future);
  return service == null ? const [] : ZMedia(service).asked();
});

class _AskedBefore extends ConsumerWidget {
  const new();

  @override
  Widget build(BuildContext context, WidgetRef ref) => ref
      .watch(_askedBooksProvider)
      .when(
        loading: () => const Center(child: CircularProgressIndicator()),
        error: (e, _) => ErrorRetryWidget(
          '$e',
          onRetry: () => ref.invalidate(_askedBooksProvider),
        ),
        data: (books) => RefreshIndicator(
          onRefresh: () => ref.refresh(_askedBooksProvider.future),
          child: ListView(
            children: [
              if (books.isEmpty)
                _Hint(l10n.nothingRequested)
              else
                Padding(
                  padding: const .symmetric(horizontal: 16, vertical: 8),
                  child: Text(
                    l10n.requestedBefore,
                    style: Theme.of(context).textTheme.titleSmall,
                  ),
                ),
              for (final book in books)
                ListTile(
                  title: Text(book.title),
                  subtitle: Text(
                    [
                      book.state,
                      book.message,
                    ].where((t) => t.isNotEmpty).join(' · '),
                  ),
                ),
            ],
          ),
        ),
      );
}
