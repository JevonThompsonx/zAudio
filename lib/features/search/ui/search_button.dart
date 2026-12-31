import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';
import 'package:zaudio/app/config/router.dart';
import 'package:zaudio/app/init.dart';

class SearchButton extends StatelessWidget {
  const new({super.key});

  @override
  Widget build(BuildContext context) {
    return IconButton(
      tooltip: l10n.search,
      onPressed: () => context.push(AppRoute.search.path),
      icon: const Icon(Icons.search),
    );
  }
}
