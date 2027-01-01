import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:zaudio/shared/widgets/expandable_text.dart';

import '../../helpers/init_globals.dart';

void main() {
  setUpAll(initGlobals);
  tearDownAll(disposeGlobals);

  testWidgets('a screen reader hears what opens and closes', (tester) async {
    await tester.pumpWidget(
      const MaterialApp(
        home: Scaffold(body: ExpandableHtml(data: 'A road.')),
      ),
    );
    expect(find.bySemanticsLabel('Description'), findsOneWidget);

    await tester.tap(find.byIcon(Icons.keyboard_arrow_down));
    await tester.pumpAndSettle();

    expect(find.bySemanticsLabel('Collapse'), findsOneWidget);
  });
}
