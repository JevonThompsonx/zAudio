import 'package:flutter_widget_from_html_core/flutter_widget_from_html_core.dart';
import 'package:material_ui/material_ui.dart';
import 'package:url_launcher/url_launcher.dart';

/// Descriptions come from book shops. A picture in them would tell the shop's
/// server who reads it, and the app talks to the owner's servers only.
class _NoWebImages extends WidgetFactory {
  @override
  ImageProvider? imageProviderFromNetwork(String url) => null;
}

const _schemes = {'http', 'https', 'mailto'};

class HtmlText extends StatelessWidget {
  final String data;
  final TextStyle? style;

  const new({super.key, required this.data, this.style});

  @override
  Widget build(BuildContext context) {
    return SingleChildScrollView(
      physics: const NeverScrollableScrollPhysics(),
      child: HtmlWidget(
        data,
        factoryBuilder: _NoWebImages.new,
        textStyle: style,
        onTapUrl: (url) async {
          final link = Uri.tryParse(url);
          // The text comes from a server, so it may not open just any app.
          if (link != null && _schemes.contains(link.scheme)) {
            return launchUrl(link);
          }
          return false;
        },
      ),
    );
  }
}
