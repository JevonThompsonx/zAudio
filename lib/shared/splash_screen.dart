import 'package:material_ui/material_ui.dart';
import 'package:zaudio/app/config/constants.dart';
import 'package:zaudio/shared/widgets/waveform.dart';

class SplashScreen extends StatelessWidget {
  const new({super.key});

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      body: Center(
        child: Column(
          mainAxisAlignment: .center,
          children: [
            Image.asset(appIcon, width: 150, height: 150),
            const SizedBox(height: 8),
            const RandomWaveform(
              barCount: 24,
              barMaxHeight: 48,
              barSpacing: 3,
              barWidth: 3,
            ),
          ],
        ),
      ),
    );
  }
}
