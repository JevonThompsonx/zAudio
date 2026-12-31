import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:zaudio/app/init.dart';
import 'package:zaudio/features/ai/logic/services.dart';
import 'package:zaudio/features/ai/logic/tiers.dart';

import '../../../helpers/init_globals.dart';

class _Capture extends Interceptor {
  new(this.answer);

  final Map<String, dynamic> answer;
  final requests = <RequestOptions>[];

  @override
  void onRequest(RequestOptions options, RequestInterceptorHandler handler) {
    requests.add(options);
    handler.resolve(
      Response(requestOptions: options, statusCode: 200, data: answer),
    );
  }
}

/// Answers every request with a status and a body, or with no connection.
class _Refuse extends Interceptor {
  new(this.code, [this.body]);

  final int? code;
  final Object? body;

  @override
  void onRequest(RequestOptions options, RequestInterceptorHandler handler) =>
      handler.reject(
        DioException(
          requestOptions: options,
          type: code == null ? .connectionError : .badResponse,
          response: code == null
              ? null
              : Response(requestOptions: options, statusCode: code, data: body),
        ),
      );
}

void main() {
  setUpAll(initGlobals);
  tearDownAll(disposeGlobals);

  Future<String> chatError(int? code, [Object? body]) async {
    final dio = Dio()..interceptors.add(_Refuse(code, body));
    try {
      await AiServer(const Service('http://a', 'k'), dio: dio).chat('s', 'u');
      return '';
    } on AiException catch (e) {
      return e.message;
    }
  }

  test('a failure is told in words, without the address or the key', () async {
    expect(await chatError(401), l10n.serverKeyRefused);
    expect(await chatError(null), l10n.serverUnreachable);
    expect(await chatError(503, {'detail': 'Busy.'}), 'Busy.');
    expect(await chatError(500, '<html>'), l10n.serverAnswered(500));
  });

  test('the server says whether its text model is ready', () async {
    Future<String?> model(Map<String, dynamic> answer) => AiServer(
      const Service('http://a', 'k'),
      dio: Dio()..interceptors.add(_Capture(answer)),
    ).textModel();

    expect(
      await model({
        'text': {'model': 'small', 'ready': true},
      }),
      'small',
    );
    expect(
      await model({
        'text': {'model': 'small', 'ready': false},
      }),
      isNull,
    );
    await expectLater(model({'ok': true}), throwsA(isA<AiException>()));
  });

  test('zMedia lists the books asked for, and knows what is there', () async {
    ZMedia zmedia(Map<String, dynamic> answer) => ZMedia(
      const Service('https://media.home', 'k'),
      dio: Dio()..interceptors.add(_Capture(answer)),
    );

    final asked = await zmedia({
      'requests': [
        {'kind': 'book', 'title': 'Dune', 'state': 'searching'},
        {'kind': 'comic', 'title': 'Saga', 'state': 'searching'},
        {'kind': 'book', 'title': 'Emma', 'state': 'cancelled'},
      ],
    }).asked();
    expect([for (final a in asked) a.title], ['Dune']);

    final found = await zmedia({
      'results': [
        {
          'key': '1',
          'title': 'Dune',
          'have': {'id': 'x'},
        },
        {'key': '2', 'title': 'Emma', 'have': null},
      ],
    }).searchBooks('x');
    expect([for (final f in found) f.have], [true, false]);

    await expectLater(
      zmedia({'name': 'other'}).check(),
      throwsA(isA<AiException>()),
    );
  });

  test('the home server gets the secret and no leave to pay', () async {
    final sent = _Capture({'content': 'yes', 'paid': false});
    final dio = Dio()..interceptors.add(sent);

    final answer = await AiServer(
      const Service('http://ai.home:8766/', 'sesame'),
      dio: dio,
    ).chat('system', 'user');

    final request = sent.requests.single;
    expect(answer, 'yes');
    expect(request.uri.toString(), 'http://ai.home:8766/chat');
    expect(request.headers['X-Auth-Secret'], 'sesame');
    expect(request.headers, isNot(contains('X-Allow-Paid')));
    // The secret must not follow a redirect to another host.
    expect(request.followRedirects, isFalse);
  });

  test('zMedia is asked for books only, then to fetch one', () async {
    final sent = _Capture({
      'results': [
        {'key': 'readmeabook:book:B1', 'title': 'Dune', 'by': 'Frank Herbert'},
      ],
    });
    final dio = Dio()..interceptors.add(sent);
    final zmedia = ZMedia(
      const Service('https://media.home', 'zmm-1'),
      dio: dio,
    );

    final found = await zmedia.searchBooks('dune');
    await zmedia.request(found.single.key);

    expect(sent.requests.first.uri.path, '/v1/search');
    expect(sent.requests.first.uri.queryParameters, {
      'q': 'dune',
      'kind': 'book',
    });
    expect(sent.requests.last.data, {'key': 'readmeabook:book:B1'});
    expect(sent.requests.last.headers['Authorization'], 'Bearer zmm-1');
  });

  test('a bare host name is reached over https', () {
    expect(Service.address(' ai.example.com '), 'https://ai.example.com');
    expect(Service.address('http://10.0.0.5:8766'), 'http://10.0.0.5:8766');
    expect(Service.address(''), '');
  });
}
