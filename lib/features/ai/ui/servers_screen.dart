import 'dart:async';

import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:material_ui/material_ui.dart';
import 'package:zaudio/app/config/router.dart';
import 'package:zaudio/app/init.dart';
import 'package:zaudio/app/providers/connection_providers.dart';
import 'package:zaudio/app/providers/settings_provider.dart';
import 'package:zaudio/features/ai/logic/phone_model.dart';
import 'package:zaudio/features/ai/logic/services.dart';
import 'package:zaudio/features/ai/logic/tiers.dart';
import 'package:zaudio/shared/helpers/extensions.dart';
import 'package:zaudio/shared/helpers/helpers.dart';
import 'package:zaudio/shared/helpers/local_network.dart';

const _testSystem = 'You answer in one short sentence.';
const _testQuestion = 'Name one good reason to listen to a book.';

class AiSettingsTile extends StatelessWidget {
  const new({super.key});

  @override
  Widget build(BuildContext context) => ListTile(
    leading: const Icon(Icons.auto_awesome_outlined),
    trailing: const Icon(Icons.chevron_right),
    title: Text(l10n.homeServers),
    subtitle: Text(l10n.aiSettingsSubtitle),
    onTap: () => context.push(AppRoute.servers.path),
  );
}

/// Where AI may run, the models on this phone, and the owner's servers.
class ServersScreen extends ConsumerWidget {
  const new({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final models = ref.watch(phoneModelsProvider);
    return Scaffold(
      appBar: AppBar(title: Text(l10n.homeServers)),
      // Not a lazy list: that would forget what was typed when it scrolls away.
      body: SingleChildScrollView(
        padding: const .all(16),
        child: Column(
          crossAxisAlignment: .stretch,
          children: [
            Text(l10n.aiSparkNote),
            _Heading(l10n.aiRouteTitle),
            Card(
              clipBehavior: .antiAlias,
              child: RadioGroup<AiRoute>(
                groupValue: ref.watch(aiRouteProvider),
                onChanged: (route) {
                  if (route != null) {
                    ref.read(appSettingsProvider.notifier).setAiRoute(route);
                  }
                },
                child: Column(
                  children: [
                    for (final (route, title, note) in [
                      (AiRoute.auto, l10n.aiRouteAuto, l10n.aiRouteAutoNote),
                      (
                        AiRoute.phoneOnly,
                        l10n.aiRoutePhone,
                        l10n.aiRoutePhoneNote,
                      ),
                      (
                        AiRoute.serverOnly,
                        l10n.aiRouteServer,
                        l10n.aiRouteServerNote,
                      ),
                    ])
                      RadioListTile(
                        value: route,
                        title: Text(title),
                        subtitle: Text(note),
                      ),
                  ],
                ),
              ),
            ),
            _Heading(l10n.onThisPhone),
            ...switch (models) {
              AsyncData(value: final list) when list.isNotEmpty => [
                for (final model in list)
                  Padding(
                    padding: const .only(bottom: 12),
                    child: _ModelCard(model),
                  ),
              ],
              AsyncLoading() => const [LinearProgressIndicator()],
              AsyncError() => [
                Text(l10n.phoneModelsError),
                const SizedBox(height: 8),
                Align(
                  alignment: .centerLeft,
                  child: OutlinedButton(
                    onPressed: () => ref.invalidate(phoneModelsProvider),
                    child: Text(l10n.retry),
                  ),
                ),
              ],
              _ => [Text(l10n.phoneModelsUnavailable)],
            },
            _Heading(l10n.yourServers),
            _ServerForm(.ai, l10n.aiServer, l10n.aiServerNote),
            const SizedBox(height: 12),
            _ServerForm(.zmedia, 'zMedia', l10n.zmediaNote),
          ],
        ),
      ),
    );
  }
}

class _Heading extends StatelessWidget {
  const new(this.text);

  final String text;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const .fromLTRB(4, 24, 4, 8),
    child: Semantics(
      header: true,
      child: Text(
        text,
        style: Theme.of(context).textTheme.titleSmall
            ?.copyWith(color: Theme.of(context).colorScheme.primary),
      ),
    ),
  );
}

/// How a test went, in words.
typedef _TestResult = ({bool ok, String text});

/// Runs a test and says how long the answer took.
Future<_TestResult> _tried(Future<String> Function() test) async {
  final watch = Stopwatch()..start();
  try {
    final answer = await test();
    final seconds = (watch.elapsedMilliseconds / 1000).toStringAsFixed(1);
    return (ok: true, text: l10n.testAnswer(seconds, answer));
  } catch (e) {
    return (ok: false, text: '$e');
  }
}

class _TestLine extends StatelessWidget {
  const new({required this.busy, required this.result});

  final bool busy;
  final _TestResult? result;

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    if (busy) {
      return const Padding(
        padding: .only(top: 12),
        child: LinearProgressIndicator(),
      );
    }
    final result = this.result;
    if (result == null) return const SizedBox.shrink();
    return Padding(
      padding: const .only(top: 12),
      child: Semantics(
        liveRegion: true,
        child: Row(
          spacing: 8,
          children: [
            Icon(
              result.ok ? Icons.check_circle_outline : Icons.error_outline,
              color: result.ok ? scheme.primary : scheme.error,
            ),
            Expanded(child: Text(result.text)),
          ],
        ),
      ),
    );
  }
}

Future<bool> _confirm(
  BuildContext context, {
  required String title,
  required String note,
  required String action,
}) async =>
    await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        title: Text(title),
        content: Text(note),
        actions: [
          TextButton(
            onPressed: () => Navigator.of(context).pop(),
            child: Text(l10n.cancel),
          ),
          FilledButton(
            onPressed: () => Navigator.of(context).pop(true),
            child: Text(action),
          ),
        ],
      ),
    ) ??
    false;

class _ModelCard extends ConsumerStatefulWidget {
  const new(this.model);

  final PhoneModelInfo model;

  @override
  ConsumerState<_ModelCard> createState() => _ModelCardState();
}

class _ModelCardState extends ConsumerState<_ModelCard> {
  var _testing = false;
  _TestResult? _result;

  PhoneModel get _phone => ref.read(phoneModelProvider);
  String _size(int bytes) => formatBytes(bytes, useBinary: false);

  Future<void> _download() async {
    final model = widget.model;
    if (ref.read(connectionTypeProvider) == .mobile) {
      final ok = await _confirm(
        context,
        title: l10n.meteredTitle,
        note: l10n.meteredNote(_size(model.bytes - model.done)),
        action: l10n.download,
      );
      if (!ok) return;
    }
    await _phone.download(model.id);
  }

  Future<void> _delete() async {
    final model = widget.model;
    final ok = await _confirm(
      context,
      title: l10n.deleteModelQ,
      note: l10n.deleteModelNote(
        _size(model.state == .installed ? model.bytes : model.done),
      ),
      action: l10n.delete,
    );
    if (!ok) return;
    if (mounted) setState(() => _result = null);
    await _phone.delete(model.id);
  }

  Future<void> _test() async {
    setState(() => _testing = true);
    final result = await _tried(
      () async =>
          await _phone.ask(
            _testSystem,
            _testQuestion,
            most: 60,
            model: widget.model.id,
          ) ??
          (throw AiException(l10n.aiNoSense)),
    );
    if (mounted) {
      setState(() {
        _testing = false;
        _result = result;
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    final model = widget.model;
    final theme = Theme.of(context);
    final error = theme.textTheme.bodyMedium?.copyWith(
      color: theme.colorScheme.error,
    );
    return Card(
      child: Padding(
        padding: const .all(16),
        child: Column(
          crossAxisAlignment: .stretch,
          children: [
            Text(
              model.writes ? l10n.modelLarge : l10n.modelSmall,
              style: theme.textTheme.titleMedium,
            ),
            Text(model.writes ? l10n.modelLargeNote : l10n.modelSmallNote),
            Text(model.credit, style: theme.textTheme.bodySmall),
            if (model.tooBig) Text(l10n.modelTooBig, style: error),
            if (model.error case final text?) Text(text, style: error),
            const SizedBox(height: 12),
            if (model.state == .downloading) ...[
              LinearProgressIndicator(
                value: model.done == 0 ? null : model.done / model.bytes,
              ),
              const SizedBox(height: 4),
              Text('${_size(model.done)} / ${_size(model.bytes)}'),
            ],
            OverflowBar(
              spacing: 8,
              alignment: .end,
              children: [
                if (model.state == .installed || model.done > 0)
                  TextButton(onPressed: _delete, child: Text(l10n.delete)),
                switch (model.state) {
                  .missing => FilledButton(
                    onPressed: _download,
                    child: Text(
                      model.done > 0
                          ? l10n.resumeSize(_size(model.bytes - model.done))
                          : l10n.downloadSize(_size(model.bytes)),
                    ),
                  ),
                  .downloading => OutlinedButton(
                    onPressed: () => _phone.pause(model.id),
                    child: Text(l10n.pause),
                  ),
                  .installed => FilledButton.tonal(
                    onPressed: _testing ? null : _test,
                    child: Text(l10n.test),
                  ),
                },
              ],
            ),
            _TestLine(busy: _testing, result: _result),
          ],
        ),
      ),
    );
  }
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
  var _hidden = true;
  var _testing = false;
  _TestResult? _result;

  @override
  void initState() {
    super.initState();
    unawaited(_load());
  }

  Future<void> _load() async {
    try {
      final service = await ref.read(serviceProvider(widget.kind).future);
      if (!mounted || service == null) return;
      _url.text = service.url;
      _key.text = service.key;
    } catch (_) {
      // Android could not open its key store. Entering both again repairs it.
      if (mounted) {
        setState(() => _result = (ok: false, text: l10n.serverNotReadable));
      }
    }
  }

  @override
  void dispose() {
    _url.dispose();
    _key.dispose();
    super.dispose();
  }

  Future<void> _save() async {
    final url = Service.address(_url.text);
    final key = _key.text.trim();
    final uri = Uri.tryParse(url);
    if (key.isEmpty || uri == null || uri.host.isEmpty) {
      setState(() => _result = (ok: false, text: l10n.serverNeedsBoth));
      return;
    }
    if (uri.scheme != 'https' && !uri.isLocal) {
      final ok = await _confirm(
        context,
        title: l10n.serverNotEncryptedTitle,
        note: l10n.serverNotEncryptedNote,
        action: l10n.saveAnyway,
      );
      if (!ok || !mounted) return;
    }
    _url.text = url;
    // Android asks the owner before an app may reach the home network.
    await ensureLocalNetworkAccess(uri);
    if (!mounted) return;
    final silent =
        widget.kind == .ai && ref.read(aiRouteProvider) == .phoneOnly;
    setState(() => _testing = true);
    final result = await _tried(() async {
      // Kept even when the test fails: the server may only be off right now.
      await ref.read(serviceStoreProvider).write(widget.kind, url, key);
      if (mounted) ref.invalidate(serviceProvider(widget.kind));
      return silent ? '' : _test(Service(url, key));
    });
    if (mounted) {
      setState(() {
        _testing = false;
        _result = silent && result.ok
            ? (ok: true, text: l10n.savedNotTested)
            : result;
      });
    }
  }

  Future<String> _test(Service service) async {
    switch (widget.kind) {
      case .ai:
        final server = AiServer(service);
        final model = await server.textModel();
        if (model == null) throw AiException(l10n.serverNoTextModel);
        return '${await server.chat(_testSystem, _testQuestion)} ($model)';
      case .zmedia:
        await ZMedia(service).check();
        return l10n.itWorks;
    }
  }

  Future<void> _forget() async {
    await ref.read(serviceStoreProvider).write(widget.kind, '', '');
    if (!mounted) return;
    ref.invalidate(serviceProvider(widget.kind));
    setState(() {
      _url.clear();
      _key.clear();
      _result = null;
    });
    ScaffoldMessenger.of(context).showAppSnackBar(l10n.serverForgotten);
  }

  @override
  Widget build(BuildContext context) {
    final saved = ref.watch(serviceProvider(widget.kind)).value != null;
    return Card(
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
              obscureText: _hidden,
              autocorrect: false,
              enableSuggestions: false,
              decoration: InputDecoration(
                labelText: l10n.serverKey,
                suffixIcon: IconButton(
                  tooltip: _hidden ? l10n.showKey : l10n.hideKey,
                  icon: Icon(
                    _hidden
                        ? Icons.visibility_outlined
                        : Icons.visibility_off_outlined,
                  ),
                  onPressed: () => setState(() => _hidden = !_hidden),
                ),
              ),
            ),
            const SizedBox(height: 12),
            OverflowBar(
              spacing: 8,
              alignment: .end,
              children: [
                if (saved)
                  TextButton(
                    onPressed: _testing ? null : _forget,
                    child: Text(l10n.forgetServer),
                  ),
                FilledButton(
                  onPressed: _testing ? null : _save,
                  child: Text(l10n.saveAndTest),
                ),
              ],
            ),
            _TestLine(busy: _testing, result: _result),
          ],
        ),
      ),
    );
  }
}
