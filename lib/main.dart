import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:zaudio/app/config/constants.dart';
import 'package:zaudio/app/config/glass.dart';
import 'package:zaudio/app/config/keys.dart';
import 'package:zaudio/app/config/router.dart';
import 'package:zaudio/app/init.dart' as init;
import 'package:zaudio/app/providers/app_controller.dart';
import 'package:zaudio/app/providers/settings_provider.dart';
import 'package:zaudio/features/settings/logic/theme_provider.dart';
import 'package:zaudio/l10n/gen/l10n.dart';
import 'package:zaudio/shared/helpers/extensions.dart';
import 'package:zaudio/shared/helpers/own_text_scaler.dart';
import 'package:zaudio/storage/hive/boxes.dart';
import 'package:zaudio/storage/local/font_service.dart';

void main() async {
  WidgetsFlutterBinding.ensureInitialized();
  await init.setupGlobals(
    locale: WidgetsBinding.instance.platformDispatcher.locale,
  );
  await setupHive();
  await init.setupLicenses();
  final container = await init.setupProviders();
  await FontService.loadFonts(fontFamily: container.read(fontFamilyProvider));
  await init.setupDownloadServices(container);

  runApp(UncontrolledProviderScope(container: container, child: const MyApp()));
}

class MyApp extends ConsumerWidget {
  const new({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    ref.watch(appControllerProvider);

    final router = ref.watch(routerProvider);
    final themeMode = ref.watch(themeModeProvider);
    final textScaler = ref.watch(textScalerProvider);
    final liquidGlass = ref.watch(liquidGlassProvider);
    final lightTheme = ref.watch(themeDataProvider(.light));
    final darkTheme = ref.watch(themeDataProvider(.dark));

    return MaterialApp.router(
      debugShowCheckedModeBanner: false,
      scaffoldMessengerKey: globalMessengerKey,
      themeMode: themeMode,
      theme: lightTheme,
      darkTheme: darkTheme,
      routerConfig: router,
      title: appName,
      localizationsDelegates: AppLocalizations.localizationsDelegates,
      supportedLocales: AppLocalizations.supportedLocales,
      localeResolutionCallback: (locale, supported) =>
          supported.findBestMatch(locale),
      builder: (context, child) {
        init.l10n = AppLocalizations.of(context)!;
        final page = child ?? const SizedBox.shrink();
        return MediaQuery(
          data: MediaQuery.of(context).copyWith(
            textScaler: OwnTextScaler.on(
              MediaQuery.textScalerOf(context),
              textScaler,
            ),
          ),
          child: liquidGlass ? GlassBackdrop(child: page) : page,
        );
      },
    );
  }
}
