import 'dart:developer';
import 'dart:io';

import 'package:dio/dio.dart';
import 'package:zaudio/api/abs/client/interceptors.dart';
import 'package:zaudio/api/abs/endpoints/api_exception.dart';
import 'package:zaudio/api/abs/endpoints/api_routes.dart';
import 'package:zaudio/api/abs/models/enums.dart';

class ApiClient {
  final Dio _dio;
  final Uri baseUrl;
  final Future<String?> Function()? getAccessToken;
  final Future<String?> Function()? getRefreshToken;
  final Future<void> Function(String access, String refresh)? onTokensUpdated;
  final Future<void> Function()? onTokensFailure;
  final CancelToken? cancelToken;
  final List<Interceptor>? interceptors;
  final Map<String, String>? headers;

  Future<bool>? _refreshFuture;

  new({
    required this.baseUrl,
    this.getAccessToken,
    this.getRefreshToken,
    this.onTokensUpdated,
    this.onTokensFailure,
    this.cancelToken,
    this.interceptors,
    this.headers,
  }) : _dio = Dio(
         BaseOptions(
           baseUrl: baseUrl.toString(),
           connectTimeout: const Duration(seconds: 30),
           receiveTimeout: const Duration(seconds: 30),
           sendTimeout: const Duration(seconds: 30),
         ),
       ) {
    _dio.options.headers = {'Content-Type': 'application/json', ...?headers};
    _dio.interceptors.addAll([AuthInterceptor(this), ...?interceptors]);
  }

  Future<Response> handleUnauthorized(RequestOptions failedRequest) async {
    final failedToken = failedRequest.headers['Authorization']
        ?.toString()
        .replaceFirst('Bearer ', '');

    final currentToken = await getAccessToken?.call();
    if (currentToken != null && currentToken != failedToken) {
      log(
        'Token was refreshed by another request, retrying with new token',
        name: 'ApiClient',
      );
      return _retryRequest(failedRequest, currentToken);
    }

    _refreshFuture ??= refreshAccessToken();

    try {
      final renewed = await _refreshFuture!;

      if (!renewed) {
        await onTokensFailure?.call();
        throw const ApiException(
          'Your session has expired. Please login again.',
          statusCode: 401,
        );
      }

      final newToken = await getAccessToken?.call();
      return await _retryRequest(failedRequest, newToken!);
    } finally {
      _refreshFuture = null;
    }
  }

  Future<Response> _retryRequest(RequestOptions options, String token) {
    options.headers['Authorization'] = 'Bearer $token';
    // A form can only be read once.
    final data = options.data;
    if (data is FormData) options.data = data.clone();
    return _plainDio().fetch(options);
  }

  /// Without the [AuthInterceptor]. That one handles one error at a time and is
  /// busy with the 401 that led here, so a second error would wait for ever.
  Dio _plainDio() => Dio(_dio.options)
    ..httpClientAdapter = _dio.httpClientAdapter
    ..interceptors.addAll([...?interceptors]);

  /// False when the server refuses to renew the sign-in. Throws when it could
  /// not be asked: that says nothing about the sign-in, so the user stays.
  Future<bool> refreshAccessToken() async {
    final refreshToken = await getRefreshToken?.call();
    if (refreshToken == null) return false;

    try {
      final refreshDio = _plainDio();

      final res = await refreshDio.post(
        ApiRoutes.authRefresh,
        options: Options(headers: {'x-refresh-token': refreshToken}),
      );

      if (res.data case {
        'user': {
          'accessToken': final String access,
          'refreshToken': final String refresh,
        },
      }) {
        await onTokensUpdated?.call(access, refresh);
        return true;
      }
      // For example the page of a hotel network.
      throw const ApiException('The answer to the token refresh is unknown');
    } on DioException catch (e, st) {
      log('Token Refresh Failed: $e', name: 'ApiClient', stackTrace: st);
      final status = e.response?.statusCode;
      if (status == 401 || status == 403) return false;
      rethrow;
    }
  }

  Future<Response<T>> request<T>(
    String path, {
    required HttpMethod method,
    Map<String, dynamic>? query,
    Object? body,
    Map<String, dynamic>? headers,
    bool? followRedirects,
    Cookie? cookie,
    ResponseType? responseType,
    Options? options,
    CancelToken? requestCancelToken,
    ProgressCallback? onSendProgress,
    Map<String, dynamic>? extra,
  }) async {
    try {
      final response = await _dio.request<T>(
        path,
        data: body,
        queryParameters: query,
        options:
            options ??
            Options(
              method: method.name,
              responseType: responseType,
              headers: {
                ...?headers,
                if (cookie != null &&
                    cookie.name.isNotEmpty &&
                    cookie.value.isNotEmpty)
                  'Cookie': '${cookie.name}=${cookie.value}',
              },
              followRedirects: followRedirects,
              extra: extra,
            ),
        cancelToken: requestCancelToken ?? cancelToken,
        onSendProgress: onSendProgress,
      );
      return response;
    } catch (e, st) {
      throw mapException(e, st);
    }
  }

  void dispose() => _dio.close();
}
