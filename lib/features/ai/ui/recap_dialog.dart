import 'package:dio/dio.dart' show CancelToken;
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';
import 'package:zaudio/app/config/router.dart';
import 'package:zaudio/app/init.dart';
import 'package:zaudio/app/providers/api_providers.dart';
import 'package:zaudio/app/providers/authenticated_user_provider.dart';
import 'package:zaudio/features/ai/logic/ai_reader.dart';
import 'package:zaudio/features/ai/logic/recap.dart';
import 'package:zaudio/features/ai/logic/tiers.dart';

/// "Where was I?": the home server writes down what was last heard, and a
/// model sums it up. Nothing is sent before this dialog is opened.
Future<void> showRecapDialog(
  BuildContext context,
  String itemId,
  Duration position,
) => showDialog<void>(
  context: context,
  builder: (_) => RecapDialog(itemId, position),
);

class RecapDialog extends ConsumerStatefulWidget {
  const new(this.itemId, this.position, {super.key});

  final String itemId;
  final Duration position;

  @override
  ConsumerState<RecapDialog> createState() => _RecapDialogState();
}

class _RecapDialogState extends ConsumerState<RecapDialog> {
  final _cancel = CancelToken();
  RecapStage _stage = .audio;
  Recap? _recap;
  String? _error;
  var _notSetUp = false;

  @override
  void initState() {
    super.initState();
    _make();
  }

  /// A closed dialog means: send nothing more.
  @override
  void dispose() {
    _cancel.cancel();
    super.dispose();
  }

  Future<void> _make() async {
    try {
      final reader = await ref.read(aiReaderProvider.future);
      if (!mounted) return;
      if (!canRecap(reader)) {
        setState(() => _notSetUp = true);
        return;
      }
      final recap = await makeRecap(
        reader,
        audio: () async {
          final user = await ref.read(authenticatedUserProvider.future);
          if (!mounted) throw const AiCancelled();
          return RecapAudio(ref.read(apiClientProvider(user)))
              .fetch(widget.itemId, widget.position, cancel: _cancel);
        },
        onStage: (stage) {
          if (mounted) setState(() => _stage = stage);
        },
        cancel: _cancel,
      );
      if (mounted) setState(() => _recap = recap);
    } on AiCancelled {
      return;
    } on AiException catch (e) {
      if (mounted) setState(() => _error = e.message);
    } catch (_) {
      // Audiobookshelf did not give the audio.
      if (mounted) setState(() => _error = l10n.recapFailed);
    }
  }

  Future<void> _summarize(String heard) async {
    setState(() {
      _error = null;
      _recap = null;
      _stage = .summary;
    });
    try {
      final reader = await ref.read(aiReaderProvider.future);
      if (!mounted) return;
      final recap = await summarize(heard, reader, _cancel);
      if (mounted) setState(() => _recap = recap);
    } on AiCancelled {
      return;
    } catch (e) {
      if (mounted) setState(() => _recap = Recap(heard, failure: '$e'));
    }
  }

  void _retry() {
    final heard = _recap?.heard;
    if (heard != null && heard.isNotEmpty) {
      _summarize(heard);
      return;
    }
    setState(() {
      _error = null;
      _recap = null;
      _stage = .audio;
    });
    _make();
  }

  @override
  Widget build(BuildContext context) {
    final recap = _recap;
    return AlertDialog(
      title: Text(l10n.whereWasI),
      content: SingleChildScrollView(
        child: Semantics(
          liveRegion: true,
          child: _notSetUp
              ? Text(l10n.recapNotSetUp)
              : _error != null
              ? Text(_error!)
              : recap == null
              ? _progress()
              : _result(recap),
        ),
      ),
      actions: [
        if (_notSetUp)
          TextButton(
            onPressed: () {
              final router = GoRouter.of(context);
              Navigator.of(context).pop();
              router.push(AppRoute.servers.path);
            },
            child: Text(l10n.setUp),
          ),
        if (_error != null || recap?.failure != null)
          TextButton(onPressed: _retry, child: Text(l10n.retry)),
        TextButton(
          onPressed: () => Navigator.of(context).pop(),
          child: Text(l10n.close),
        ),
      ],
    );
  }

  Widget _progress() => Column(
    mainAxisSize: .min,
    crossAxisAlignment: .stretch,
    spacing: 12,
    children: [
      LinearProgressIndicator(
        value: _stage.index / RecapStage.values.length + 0.1,
      ),
      Text(switch (_stage) {
        .audio => l10n.recapStageAudio,
        .words => l10n.recapStageWords,
        .summary => l10n.recapStageSummary,
      }),
    ],
  );

  Widget _result(Recap recap) {
    if (recap.heard.isEmpty) return Text(l10n.recapNothingHeard);
    final theme = Theme.of(context);
    final small = theme.textTheme.bodySmall?.copyWith(
      color: theme.colorScheme.onSurfaceVariant,
    );
    return Column(
      mainAxisSize: .min,
      crossAxisAlignment: .stretch,
      spacing: 12,
      children: [
        if (recap.summary case final summary?) ...[
          Text(summary, style: theme.textTheme.bodyLarge),
          Row(
            spacing: 8,
            children: [
              Icon(Icons.auto_awesome, size: 16, color: small?.color),
              Expanded(
                child: Text(
                  recap.tier == .phone
                      ? l10n.writtenOnPhone
                      : l10n.writtenOnServer,
                  style: small,
                ),
              ),
            ],
          ),
        ] else
          Text('${l10n.recapNoSummary}\n${recap.failure}'),
        ExpansionTile(
          tilePadding: .zero,
          // Without a summary the words themselves are the answer.
          initiallyExpanded: recap.summary == null,
          title: Text(l10n.recapHeard),
          children: [SelectableText(recap.heard)],
        ),
      ],
    );
  }
}
