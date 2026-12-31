import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:zaudio/api/abs/abs_api.dart';

class _Capture extends Interceptor {
  final requests = <RequestOptions>[];

  @override
  void onRequest(RequestOptions options, RequestInterceptorHandler handler) {
    requests.add(options);
    handler.resolve(Response(requestOptions: options, statusCode: 200));
  }
}

void main() {
  late _Capture sent;
  late ApiClient client;

  setUp(() {
    sent = _Capture();
    client = ApiClient(
      baseUrl: Uri.parse('https://abs.example'),
      interceptors: [sent],
    );
  });

  test('removing an item keeps its files unless asked', () async {
    await ItemApi(client).delete('li_1');

    expect(sent.requests.single.method, 'DELETE');
    expect(sent.requests.single.path, '/api/items/li_1');
    expect(sent.requests.single.queryParameters, isEmpty);
  });

  test('deleting the files asks the server for a hard delete', () async {
    await ItemApi(client).delete('li_1', deleteFiles: true);

    expect(sent.requests.single.queryParameters, {'hard': 1});
  });

  test('upload sends the folder, the names and every file', () async {
    await LibraryApi(client).upload(
      libraryId: 'lib_1',
      folderId: 'fol_1',
      title: 'Dune',
      author: 'Frank Herbert',
      series: '',
      files: const [
        FileUpload.fromBytes(filename: '01.mp3', bytes: [1]),
        FileUpload.fromBytes(filename: '02.mp3', bytes: [2]),
      ],
    );

    final request = sent.requests.single;
    final form = request.data as FormData;
    expect(request.path, '/api/upload');
    expect(Map.fromEntries(form.fields), {
      'library': 'lib_1',
      'folder': 'fol_1',
      'title': 'Dune',
      'author': 'Frank Herbert',
    });
    expect(form.files.map((f) => f.value.filename), ['01.mp3', '02.mp3']);
    // A large book takes longer than the usual 30 seconds.
    expect(request.sendTimeout, greaterThan(const Duration(minutes: 30)));
  });
}
