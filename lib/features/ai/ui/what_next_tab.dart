part of 'assistant_screen.dart';

class _WhatNextTab extends StatelessWidget {
  const new();

  @override
  Widget build(BuildContext context) => _Books((books) {
    final picks = whatNext(books);
    return ListView(
      children: [
        Padding(
          padding: const .fromLTRB(16, 16, 16, 8),
          child: OutlinedButton.icon(
            icon: const Icon(Icons.casino_outlined),
            label: Text(l10n.surpriseMe),
            onPressed: () {
              final left = [
                for (final book in books)
                  if (book.state == .notStarted) book,
              ];
              if (left.isEmpty) {
                ScaffoldMessenger.of(context)
                    .showAppSnackBar(l10n.surpriseEmpty);
                return;
              }
              final book = left[Random().nextInt(left.length)];
              context.push(AppRoute.itemDetail.withId(book.id));
            },
          ),
        ),
        if (picks.isEmpty) _Hint(l10n.whatNextEmpty),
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
