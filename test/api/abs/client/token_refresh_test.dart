import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:zaudio/api/abs/abs_api.dart';

/// Answers each request with what [answer] says: a status, or null for no
/// connection.
class _Server extends Interceptor {
  new(this.answer);

  final int? Function(RequestOptions request) answer;
  final List<RequestOptions> refreshes = [];

  @override
  void onRequest(RequestOptions options, RequestInterceptorHandler handler) {
    final refresh = options.path.contains('/auth/refresh');
    if (refresh) refreshes.add(options);
    final status = answer(options);
    if (status == 200) {
      return handler.resolve(
        Response(
          requestOptions: options,
          statusCode: 200,
          data: refresh
              ? {
                  'user': {'accessToken': 'new', 'refreshToken': 'new-refresh'},
                }
              : 'fine',
        ),
      );
    }
    handler.reject(
      status == null
          ? DioException.connectionError(
              requestOptions: options,
              reason: 'no connection',
            )
          : DioException.badResponse(
              statusCode: status,
              requestOptions: options,
              response: Response(requestOptions: options, statusCode: status),
            ),
      true,
    );
  }
}

void main() {
  late String access;
  late int logouts;

  setUp(() {
    access = 'old';
    logouts = 0;
  });

  ApiClient client(_Server server) => ApiClient(
    baseUrl: Uri.parse('https://abs.example'),
    getAccessToken: () async => access,
    getRefreshToken: () async => 'refresh',
    onTokensUpdated: (newAccess, _) async => access = newAccess,
    onTokensFailure: () async => logouts++,
    interceptors: [server],
  );

  Future<Object?> ask(ApiClient api) => api
      .request<Object?>('/api/me', method: .get)
      .then<Object?>((r) => r.data, onError: (Object e) => e)
      .timeout(const Duration(seconds: 2));

  bool isRefresh(RequestOptions r) => r.path.contains('/auth/refresh');
  bool isOld(RequestOptions r) => r.headers['Authorization'] == 'Bearer old';

  test('a renewed sign-in repeats the request', () async {
    final api = client(_Server((r) => !isRefresh(r) && isOld(r) ? 401 : 200));
    expect(await ask(api), 'fine');
    expect(logouts, 0);
  });

  for (final status in [null, 500, 503, 429]) {
    test('a refresh that fails with $status keeps the user', () async {
      final server = _Server((r) => isRefresh(r) ? status : 401);
      final error = await ask(client(server));

      expect(logouts, 0);
      expect(error, isA<ApiException>());
      // What really happened, not "not signed in".
      expect(
        (error! as ApiException).type,
        isNot(ApiExceptionType.unauthorized),
      );
    });
  }

  for (final status in [401, 403]) {
    test('a refresh that is refused with $status signs out', () async {
      final api = client(_Server((r) => isRefresh(r) ? status : 401));
      expect(await ask(api), isA<ApiException>());
      expect(logouts, 1);
    });
  }

  test('the refresh has a time limit', () async {
    final server = _Server((r) => isRefresh(r) ? 503 : 401);
    await ask(client(server));
    final limits = server.refreshes.single;
    expect(limits.connectTimeout, isNotNull);
    expect(limits.receiveTimeout, isNotNull);
  });

  for (final status in [401, 404, 500]) {
    test(
      'a repeated request that fails with $status does not block the next',
      () async {
        final api = client(
          _Server((r) {
            if (isRefresh(r)) return 200;
            return isOld(r) ? 401 : status;
          }),
        );
        final error = await ask(api);
        expect((error! as ApiException).statusCode, status);
        access = 'old';
        expect(await ask(api), isA<ApiException>());
        expect(logouts, 0);
      },
    );
  }
}
