import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:material_ui/material_ui.dart';
import 'package:zaudio/app/init.dart';
import 'package:zaudio/features/ai/logic/services.dart';
import 'package:zaudio/shared/helpers/extensions.dart';
import 'package:zaudio/shared/helpers/local_network.dart';

class ServersScreen extends StatelessWidget {
  const new({super.key});

  @override
  Widget build(BuildContext context) => Scaffold(
    appBar: AppBar(title: Text(l10n.homeServers)),
    body: ListView(
      padding: const .all(16),
      children: [
        _ServerForm(ServiceKind.ai, l10n.aiServer, l10n.aiServerNote),
        const SizedBox(height: 16),
        _ServerForm(ServiceKind.zmedia, 'zMedia', l10n.zmediaNote),
      ],
    ),
  );
}

class _ServerForm extends ConsumerStatefulWidget {
  const new(this.kind, this.name, this.note);

  final ServiceKind kind;
  final String name;
  final String note;

  @override
  ConsumerState<_ServerForm> createState() => _ServerFormState();
}

class _ServerFormState extends ConsumerState<_ServerForm> {
  final _url = TextEditingController();
  final _key = TextEditingController();

  @override
  void initState() {
    super.initState();
    ref.read(serviceProvider(widget.kind).future).then((service) {
      if (!mounted || service == null) return;
      _url.text = service.url;
      _key.text = service.key;
    });
  }

  @override
  void dispose() {
    _url.dispose();
    _key.dispose();
    super.dispose();
  }

  Future<void> _save() async {
    final messenger = ScaffoldMessenger.of(context);
    final url = Service.address(_url.text);
    _url.text = url;
    await const ServiceStore().write(widget.kind, url, _key.text);
    ref.invalidate(serviceProvider(widget.kind));
    final uri = Uri.tryParse(url);
    final exposed = uri != null && uri.scheme == 'http' && !uri.isLocal;
    messenger.showAppSnackBar(
      exposed ? l10n.savedNotEncrypted : l10n.success,
      isError: exposed,
    );
  }

  @override
  Widget build(BuildContext context) => Card(
    child: Padding(
      padding: const .all(16),
      child: Column(
        crossAxisAlignment: .stretch,
        children: [
          Text(widget.name, style: Theme.of(context).textTheme.titleMedium),
          Text(widget.note),
          const SizedBox(height: 12),
          TextField(
            controller: _url,
            keyboardType: .url,
            autocorrect: false,
            decoration: InputDecoration(labelText: l10n.serverAddress),
          ),
          const SizedBox(height: 12),
          TextField(
            controller: _key,
            obscureText: true,
            autocorrect: false,
            enableSuggestions: false,
            decoration: InputDecoration(labelText: l10n.serverKey),
          ),
          const SizedBox(height: 12),
          FilledButton(onPressed: _save, child: Text(l10n.save)),
        ],
      ),
    ),
  );
}
