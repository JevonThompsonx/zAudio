part of 'assistant_screen.dart';

class _AskTab extends ConsumerStatefulWidget {
  const new();

  @override
  ConsumerState<_AskTab> createState() => _AskTabState();
}

class _AskTabState extends ConsumerState<_AskTab>
    with AutomaticKeepAliveClientMixin {
  SmartQuery? _query;
  var _busy = false;

  /// Who read the wish, shown so the owner knows what left the phone.
  String? _readBy;

  @override
  bool get wantKeepAlive => true;

  Future<void> _ask(String input, List<BookInfo> books) async {
    if (input.trim().isEmpty) return;
    final genres = {for (final b in books) ...b.genres}.toList()..sort();
    final plain = SmartQuery.parse(input, genres);
    setState(() {
      _query = plain;
      _readBy = l10n.readOnPhone;
    });
    // The model is only asked when plain code finds nothing.
    if (books.any(plain.matches)) return;

    final service = await ref.read(serviceProvider(ServiceKind.ai).future);
    if (service == null || !mounted) return;
    setState(() => _busy = true);
    try {
      final answer = await AiServer(service)
          .chat(SmartQuery.prompt(genres), input);
      final better = SmartQuery.fromModel(answer, input: input, genres: genres);
      if (mounted && better != null) {
        setState(() {
          _query = better;
          _readBy = l10n.readOnServer;
        });
      }
    } catch (_) {
      if (mounted) setState(() => _readBy = l10n.serverFailed);
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    super.build(context);
    return _Books((books) {
      final query = _query;
      final found = query == null
          ? const <BookInfo>[]
          : books.where(query.matches).toList();
      return Column(
        children: [
          Padding(
            padding: const .all(16),
            child: TextField(
              textInputAction: .search,
              decoration: InputDecoration(labelText: l10n.askHint),
              onSubmitted: (input) => _ask(input, books),
            ),
          ),
          if (_busy) const LinearProgressIndicator(),
          if (_readBy != null) Text(_readBy!),
          Expanded(
            child: query != null && found.isEmpty && !_busy
                ? _Hint(l10n.nothingFound)
                : ListView.builder(
                    itemCount: found.length,
                    itemBuilder: (_, i) => _BookTile(found[i]),
                  ),
          ),
        ],
      );
    });
  }
}
