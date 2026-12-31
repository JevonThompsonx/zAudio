import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:zaudio/features/ai/logic/services.dart';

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

void main() {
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
