part of 'assistant_screen.dart';

class _WhatNextTab extends StatelessWidget {
  const new();

  @override
  Widget build(BuildContext context) => _Books((books) {
    final picks = whatNext(books);
    if (picks.isEmpty) return _Hint(l10n.whatNextEmpty);
    return ListView(
      children: [
        for (final pick in picks)
          _BookTile(
            pick.book,
            note: switch (pick.reason) {
              .nextInSeries => l10n.nextInSeries(pick.detail),
              .sameAuthor => l10n.youFinishedAuthor(pick.detail),
              .sameGenre => l10n.youLikeGenre(pick.detail),
            },
          ),
      ],
    );
  });
}
