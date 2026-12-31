import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';
import 'package:zaudio/api/abs/abs_api.dart';
import 'package:zaudio/app/config/router.dart';
import 'package:zaudio/app/init.dart';
import 'package:zaudio/features/series/ui/series_options_widget.dart';
import 'package:zaudio/shared/helpers/abs_model_extensions.dart';
import 'package:zaudio/shared/widgets/app_bottom_sheet.dart';
import 'package:zaudio/shared/widgets/stacked_images_card.dart';

class SeriesCard extends StatelessWidget {
  const new(this.series, {super.key});
  final Series series;

  @override
  Widget build(BuildContext context) {
    final authorName = series.books.firstOrNull?.authorName;
    final itemIds = series.books.map((b) => b.id).toList();

    return StackedImagesCard(
      onTap: () => context.push(AppRoute.seriesDetail.withId(series.id)),
      onLongPress: () => AppBottomSheet.show(
        context,
        title: l10n.more,
        body: SeriesOptionsWidget(series: series),
      ),
      itemIds: itemIds,
      title: series.name,
      subtitle: authorName,
      progress: series.finishRatio,
    );
  }
}
