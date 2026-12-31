import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:zaudio/app/init.dart';
import 'package:zaudio/app/providers/api_providers.dart';
import 'package:zaudio/app/providers/authenticated_user_provider.dart';
import 'package:zaudio/features/ai/logic/recap.dart';
import 'package:zaudio/features/ai/logic/services.dart';

/// "Where was I?": the home server writes down and sums up what was last
/// heard. Nothing is sent before this dialog is opened.
Future<void> showRecapDialog(
  BuildContext context,
  String itemId,
  Duration position,
) => showDialog<void>(
  context: context,
  builder: (_) => _RecapDialog(itemId, position),
);

class _RecapDialog extends ConsumerStatefulWidget {
  const new(this.itemId, this.position);

  final String itemId;
  final Duration position;

  @override
  ConsumerState<_RecapDialog> createState() => _RecapDialogState();
}

class _RecapDialogState extends ConsumerState<_RecapDialog> {
  late final Future<String> _recap = _make();

  Future<String> _make() async {
    final service = await ref.read(serviceProvider(ServiceKind.ai).future);
    if (service == null) return l10n.recapNotSetUp;
    final user = await ref.read(authenticatedUserProvider.future);
    final audio = await RecapAudio(ref.read(apiClientProvider(user)))
        .fetch(widget.itemId, widget.position);
    // A closed dialog means: send nothing more.
    if (!mounted) return '';
    final server = AiServer(service);
    final heard = await server.transcribe(audio);
    if (!mounted) return '';
    if (heard.trim().isEmpty) return l10n.recapNothingHeard;
    return server.chat(recapPrompt, heard);
  }

  @override
  Widget build(BuildContext context) => AlertDialog(
    title: Text(l10n.whereWasI),
    content: FutureBuilder<String>(
      future: _recap,
      builder: (context, snapshot) {
        if (snapshot.hasError) return Text(l10n.serverFailed);
        final text = snapshot.data;
        if (text == null) {
          return const Column(
            mainAxisSize: .min,
            children: [LinearProgressIndicator()],
          );
        }
        return SingleChildScrollView(child: Text(text));
      },
    ),
    actions: [
      TextButton(
        onPressed: () => Navigator.of(context).pop(),
        child: Text(l10n.close),
      ),
    ],
  );
}
