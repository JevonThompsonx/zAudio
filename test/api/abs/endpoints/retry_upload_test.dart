import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:zaudio/api/abs/abs_api.dart';

/// Reads the body like a real transport, and turns the first try away.
class _Expired extends Interceptor {
  var tries = 0;

  @override
  Future<void> onRequest(
    RequestOptions options,
    RequestInterceptorHandler handler,
  ) async {
    await (options.data as FormData).finalize().drain<void>();
    if (++tries == 1) {
      return handler.reject(
        DioException(
          requestOptions: options,
          response: Response(requestOptions: options, statusCode: 401),
        ),
        true,
      );
    }
    handler.resolve(Response(requestOptions: options, statusCode: 200));
  }
}

void main() {
  test('an upload is sent again after the sign-in was renewed', () async {
    var reads = 0;
    final server = _Expired();
    final client = ApiClient(
      baseUrl: Uri.parse('https://abs.example'),
      getAccessToken: () async => reads++ == 0 ? 'old' : 'new',
      interceptors: [server],
    );

    await LibraryApi(client).upload(
      libraryId: 'lib',
      folderId: 'fol',
      title: 'Dune',
      files: const [
        FileUpload.fromBytes(filename: '01.mp3', bytes: [1]),
      ],
    );

    expect(server.tries, 2);
  });
}
