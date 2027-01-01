import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:zaudio/shared/widgets/html_text.dart';

class _Asked extends HttpOverrides {
  final asked = <String>[];

  @override
  HttpClient createHttpClient(SecurityContext? context) => _Client(asked);
}

class _Client extends Fake implements HttpClient {
  new(this.asked);

  final List<String> asked;

  @override
  set autoUncompress(bool value) {}

  @override
  Future<HttpClientRequest> getUrl(Uri url) {
    asked.add('$url');
    throw const SocketException('not in a test');
  }
}

void main() {
  testWidgets('a description loads nothing from the internet', (tester) async {
    final web = _Asked();
    await HttpOverrides.runWithHttpOverrides(() async {
      await tester.pumpWidget(
        const MaterialApp(
          home: Scaffold(
            body: HtmlText(
              data:
                  'Before <img src="https://tracker.example/a.png"> after '
                  '<div style="background-image: '
                  'url(https://tracker.example/b.png)">x</div>',
            ),
          ),
        ),
      );
      await tester.pumpAndSettle();
    }, web);

    expect(web.asked, isEmpty);
    expect(find.textContaining('Before', findRichText: true), findsOneWidget);
    expect(find.textContaining('after', findRichText: true), findsOneWidget);
    expect(tester.takeException(), isNull);
  });
}
