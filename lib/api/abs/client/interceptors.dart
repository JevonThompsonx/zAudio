import 'package:dio/dio.dart';
import 'package:zaudio/api/abs/client/api_client.dart';
import 'package:zaudio/api/abs/endpoints/api_routes.dart';

class AuthInterceptor extends QueuedInterceptorsWrapper {
  final ApiClient api;

  new(this.api);

  @override
  Future<void> onRequest(
    RequestOptions options,
    RequestInterceptorHandler handler,
  ) async {
    final accessToken = await api.getAccessToken?.call();
    if (accessToken != null) {
      options.headers['Authorization'] = 'Bearer $accessToken';
    }

    handler.next(options);
  }

  @override
  Future<void> onError(
    DioException err,
    ErrorInterceptorHandler handler,
  ) async {
    final isAuthRoute =
        err.requestOptions.path.contains(ApiRoutes.authRefresh) ||
        err.requestOptions.path.contains(ApiRoutes.login);
    if (err.response?.statusCode == 401 && !isAuthRoute) {
      try {
        final response = await api.handleUnauthorized(err.requestOptions);
        return handler.resolve(response);
      } on DioException catch (e) {
        // What went wrong now, for the request that was asked for.
        return handler.next(e.copyWith(requestOptions: err.requestOptions));
      } catch (e) {
        return handler.next(err);
      }
    }

    handler.next(err);
  }
}
