import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';
import 'package:zaudio/app/init.dart';
import 'package:zaudio/features/ai/ui/servers_screen.dart';
import 'package:zaudio/features/settings/logic/settings_index.dart';
import 'package:zaudio/features/settings/ui/account_section.dart';
import 'package:zaudio/features/settings/ui/advanced/advanced_settings_screen.dart';
import 'package:zaudio/features/settings/ui/appearance/appearance_screen.dart';
import 'package:zaudio/features/settings/ui/customization/customization_settings_screen.dart';
import 'package:zaudio/features/settings/ui/downloads/downloads_settings_screen.dart';
import 'package:zaudio/features/settings/ui/library/library_settings_screen.dart';
import 'package:zaudio/features/settings/ui/player_settings/player_settings_screen.dart';
import 'package:zaudio/features/settings/ui/reset_settings_action.dart';
import 'package:zaudio/features/settings/ui/reset_tips_tile.dart';
import 'package:zaudio/features/settings/ui/settings_flash_tile.dart';
import 'package:zaudio/features/settings/ui/settings_search.dart';

class SettingsScreen extends StatefulWidget {
  final SettingId? targetId;

  const new({super.key, this.targetId});

  @override
  State<SettingsScreen> createState() => _SettingsScreenState();
}

class _SettingsScreenState extends State<SettingsScreen> {
  final _targetKey = GlobalKey();

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) return;
      scrollToTarget(_targetKey);
    });
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: Text(
          l10n.settings,
          style: Theme.of(context).textTheme.titleLarge,
        ),
        leading: IconButton(
          tooltip: MaterialLocalizations.of(context).backButtonTooltip,
          onPressed: () => context.pop(),
          icon: const Icon(Icons.arrow_back),
        ),
        actions: const [SettingsSearchAction(), ResetSettingsAction()],
        actionsPadding: const .only(right: 16),
      ),
      body: SingleChildScrollView(
        child: Column(
          children: [
            FlashTile(
              isTarget: widget.targetId == .rootAppearance,
              targetKey: _targetKey,
              child: const AppearanceTile(),
            ),
            FlashTile(
              isTarget: widget.targetId == .rootPlayer,
              targetKey: _targetKey,
              child: const PlayerSettingsTile(),
            ),
            FlashTile(
              isTarget: widget.targetId == .rootDownloads,
              targetKey: _targetKey,
              child: const DownloadsSettingsTile(),
            ),
            FlashTile(
              isTarget: widget.targetId == .rootLibrary,
              targetKey: _targetKey,
              child: const LibrarySettingsTile(),
            ),
            FlashTile(
              isTarget: widget.targetId == .rootCustomization,
              targetKey: _targetKey,
              child: const CustomizationSettingsTile(),
            ),
            FlashTile(
              isTarget: widget.targetId == .rootAi,
              targetKey: _targetKey,
              child: const AiSettingsTile(),
            ),
            FlashTile(
              isTarget: widget.targetId == .rootAdvanced,
              targetKey: _targetKey,
              child: const AdvancedSettingsTile(),
            ),
            FlashTile(
              isTarget: widget.targetId == .rootResetTips,
              targetKey: _targetKey,
              child: const ResetTipsTile(),
            ),
            AccountSection(targetId: widget.targetId),
          ],
        ),
      ),
    );
  }
}
