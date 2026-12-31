import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';
import 'package:zaudio/api/abs/abs_api.dart';
import 'package:zaudio/app/config/constants.dart';
import 'package:zaudio/app/config/router.dart';
import 'package:zaudio/app/providers/settings_provider.dart';
import 'package:zaudio/features/library/ui/image_widget.dart';
import 'package:zaudio/shared/widgets/press_feedback.dart';
import 'package:zaudio/shared/widgets/stack_badge.dart';

class AuthorListTile extends ConsumerWidget {
  const new(this.author, {super.key});
  final Author author;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final theme = Theme.of(context);
    final cardSize = ref.watch(listViewImageSizeProvider);

    return PressFeedback(
      child: InkWell(
        onTap: () => context.push(AppRoute.authorDetail.withId(author.id)),
        splashFactory: NoSplash.splashFactory,
        highlightColor: Colors.transparent,
        borderRadius: .circular(kRadius),
        child: Padding(
          padding: const .fromLTRB(16, 8, 16, 8),
          child: Row(
            spacing: 8,
            children: [
              SizedBox.square(
                dimension: cardSize,
                child: ClipRRect(
                  borderRadius: .circular(kRadiusXs),
                  child: ImageWidget(
                    id: author.id,
                    type: .author,
                    updatedAt: author.updatedAt,
                    inList: true,
                  ),
                ),
              ),
              Expanded(
                child: Text(
                  author.name,
                  maxLines: 2,
                  overflow: .ellipsis,
                  style: theme.textTheme.titleSmall,
                ),
              ),
              StackBadge('${author.numBooks ?? 0}'),
            ],
          ),
        ),
      ),
    );
  }
}
