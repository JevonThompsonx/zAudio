part of 'assistant_screen.dart';

class _RequestTab extends ConsumerStatefulWidget {
  const new();

  @override
  ConsumerState<_RequestTab> createState() => _RequestTabState();
}

class _RequestTabState extends ConsumerState<_RequestTab>
    with AutomaticKeepAliveClientMixin {
  var _found = <FoundBook>[];
  final _asked = <String>{};
  var _busy = false;
  var _searched = false;

  @override
  bool get wantKeepAlive => true;

  Future<void> _run(Future<void> Function() work) async {
    final messenger = ScaffoldMessenger.of(context);
    setState(() => _busy = true);
    try {
      await work();
    } catch (_) {
      messenger.showAppSnackBar(l10n.serverFailed, isError: true);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    super.build(context);
    final service = ref.watch(serviceProvider(ServiceKind.zmedia)).value;
    if (service == null) return _Hint(l10n.zmediaNotSetUp);
    final zmedia = ZMedia(service);

    return Column(
      children: [
        Padding(
          padding: const .all(16),
          child: TextField(
            textInputAction: .search,
            decoration: InputDecoration(labelText: l10n.requestHint),
            onSubmitted: (query) {
              if (query.trim().isEmpty) return;
              _run(() async {
                final found = await zmedia.searchBooks(query.trim());
                if (mounted) {
                  setState(() {
                    _found = found;
                    _searched = true;
                  });
                }
              });
            },
          ),
        ),
        if (_busy) const LinearProgressIndicator(),
        Expanded(
          child: _searched && _found.isEmpty
              ? _Hint(l10n.nothingFound)
              : ListView(
                  children: [
                    for (final book in _found)
                      ListTile(
                        title: Text(book.title),
                        subtitle: Text(book.by),
                        trailing: _asked.contains(book.key)
                            ? const Icon(Icons.check)
                            : IconButton(
                                tooltip: l10n.request,
                                icon: const Icon(Icons.add),
                                onPressed: _busy
                                    ? null
                                    : () => _run(() async {
                                        await zmedia.request(book.key);
                                        if (mounted) {
                                          setState(() => _asked.add(book.key));
                                        }
                                      }),
                              ),
                      ),
                  ],
                ),
        ),
      ],
    );
  }
}
