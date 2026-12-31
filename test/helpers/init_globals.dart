import 'dart:ui';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:zaudio/app/init.dart';
import 'package:zaudio/app/logs/log_service.dart';
import 'package:zaudio/app/models/log_entry.dart';
import 'package:zaudio/app/providers/logs_provider.dart';
import 'package:zaudio/app/providers/settings_provider.dart';
import 'package:zaudio/l10n/gen/l10n.dart';

class FakeLogs extends LogsNotifier {
  int logsAdded = 0;

  @override
  Future<void> add(LogEntry entry) async {
    logsAdded++;
  }

  @override
  Future<void> clear() async {
    logsAdded = 0;
  }
}

late ProviderContainer _logContainer;
bool _initialized = false;

Future<void> initGlobals() async {
  if (_initialized) return;
  _initialized = true;

  l10n = await AppLocalizations.delegate.load(const Locale('en'));

  _logContainer = ProviderContainer(
    overrides: [
      enableHttpLogsProvider.overrideWithValue(false),
      logsProvider.overrideWith(FakeLogs.new),
    ],
  );
  LogService.init(_logContainer);
}

void disposeGlobals() {
  if (!_initialized) return;
  _logContainer.dispose();
  _initialized = false;
}
