import 'package:flutter_test/flutter_test.dart';
import 'package:zaudio/app/logs/redact.dart';

void main() {
  test('the sign-in code of a link is not logged', () {
    final text = redactAddresses(
      'failed zaudio://oauth?code=s3cret&state=st4te#x '
      'then /api/items/1?expanded=1',
    );
    expect(text, isNot(contains('s3cret')));
    expect(text, isNot(contains('st4te')));
    expect(text, contains('/api/items/1?expanded=1'));
  });

  for (final name in ['token', 'accessToken', 'refresh_token', 'id_token']) {
    test('$name in a link is not logged', () {
      expect(
        redactAddresses('GET /x?a=1&$name=s3cret&b=2'),
        allOf(isNot(contains('s3cret')), contains('a=1'), contains('b=2')),
      );
    });
  }
}
