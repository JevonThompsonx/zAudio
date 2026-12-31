import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:zaudio/app/logs/log_service.dart';
import 'package:zaudio/app/logs/redact.dart';
import 'package:zaudio/app/models/log_entry.dart';
import 'package:zaudio/app/providers/logs_provider.dart';
import 'package:zaudio/app/providers/settings_provider.dart';

class _Capture extends LogsNotifier {
  final entries = <LogEntry>[];

  @override
  Future<List<LogEntry>> build() async => [];

  @override
  Future<void> add(LogEntry entry) async => entries.add(entry);

  @override
  Future<void> clear() async => entries.clear();
}

void main() {
  test('a server address or IP is removed from shared text', () {
    expect(
      redactAddresses('Failed to connect to 192.168.1.20:25600'),
      'Failed to connect to <address>',
    );
    expect(
      redactAddresses('GET https://books.home.example:13378/api/items'),
      'GET https://<address>/api/items',
    );
    expect(
      redactAddresses("Failed host lookup: 'books.home.example'"),
      "Failed host lookup: '<address>'",
    );
    expect(
      redactAddresses('connect to [::1]:8080 refused'),
      'connect to <address> refused',
    );
  });

  test('the address that a refused connection names is removed', () {
    expect(
      redactAddresses(
        'Connection refused (OS Error: Connection refused, errno = 111), '
        'address = books.lan, port = 55555',
      ),
      isNot(contains('books.lan')),
    );
  });

  test('a stack trace keeps its places', () {
    const frames =
        '#0 main (package:zaudio/main.dart:12:5)\n'
        '#1 _rootRun (dart:async/zone.dart:1399:13)\n'
        '#2 f (package:zaudio/app/log_service.dart:7:3)';
    expect(redactAddresses(frames), frames);
  });

  test('a logged error keeps no server address', () async {
    final capture = _Capture();
    final container = ProviderContainer(
      overrides: [
        enableHttpLogsProvider.overrideWithValue(false),
        logsProvider.overrideWith(() => capture),
      ],
    );
    LogService.init(container);
    LogService.log(
      'connection failed',
      originalError: StateError('Failed to connect to 192.168.1.20:25600'),
    );
    await Future<void>.delayed(Duration.zero);

    expect(capture.entries.single.message, contains('<address>'));
    expect(capture.entries.single.message, isNot(contains('192.168')));
    container.dispose();
  });
}
