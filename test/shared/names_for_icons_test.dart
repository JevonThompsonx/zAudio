import 'dart:io';

import 'package:flutter_test/flutter_test.dart';

/// TalkBack reads a button that only shows an icon as "button", unless it has a
/// tooltip. This reads the source, so that no screen is forgotten.
void main() {
  test('every icon button has a name', () {
    final nameless = <String>[];
    final files = Directory('lib')
        .listSync(recursive: true)
        .whereType<File>()
        .where((f) => f.path.endsWith('.dart'));
    for (final file in files) {
      final code = file.readAsStringSync();
      final buttons = RegExp(r'\bIconButton(\.filled|\.outlined)?\(');
      for (final match in buttons.allMatches(code)) {
        var depth = 1;
        var end = match.end;
        while (depth > 0) {
          final sign = code[end++];
          if (sign == '(') depth++;
          if (sign == ')') depth--;
        }
        if (!code.substring(match.start, end).contains('tooltip:')) {
          final line = '\n'.allMatches(code.substring(0, match.start)).length;
          nameless.add('${file.path}:${line + 1}');
        }
      }
    }
    expect(nameless, isEmpty);
  });
}
