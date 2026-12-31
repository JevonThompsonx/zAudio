import 'package:riverpod_annotation/riverpod_annotation.dart';
import 'package:zaudio/api/abs/abs_api.dart';
import 'package:zaudio/app/providers/authenticated_user_provider.dart';
import 'package:zaudio/app/providers/repository_providers.dart';

part 'user_libraries_provider.g.dart';

@riverpod
Future<List<Library>> userLibraries(Ref ref) async {
  final user = await ref.watch(authenticatedUserProvider.future);
  final repo = ref.watch(libraryRepositoryProvider(user));
  return repo.getLibraries();
}
