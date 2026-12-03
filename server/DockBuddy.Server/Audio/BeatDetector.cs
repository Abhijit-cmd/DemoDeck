using System.Diagnostics;

namespace DockBuddy.Server.Audio;

internal readonly record struct BeatTiming(bool Ready, int PeriodMs, int ToNextBeatMs);

/// <summary>Extracts percussive onsets and fits a beat grid to the recent playback signal.</summary>
internal sealed class BeatDetector
{
    private const int WindowMs = 10;
    private const int MinimumPeriodMs = 280;
    private const int MaximumPeriodMs = 1100;
    private const int HistoryMs = 4600;
    private const int MaximumOnsets = 24;
    private const double MinimumGridScore = 0.53;
    private static readonly double MillisecondsPerTick = 1000.0 / Stopwatch.Frequency;

    private readonly record struct Onset(double Time, double Strength);
    private readonly record struct Grid(double Anchor, double Period, double LatestBeat, double Score, int Matches);

    private readonly object gate = new();
    private readonly List<Onset> onsets = new(MaximumOnsets);
    private int sampleRate, windowSamples, samplesInWindow;
    private float lowCoefficient, dcCoefficient, low, dc;
    private double bassEnergy, trebleEnergy, bassPeak, previousBass, previousTreble;
    private double noveltyMean, noveltyDeviation, previousNovelty, earlierNovelty, previousThreshold;
    private double previousTime, lastInputTime;
    private Grid grid;

    internal void AddSamples(ReadOnlySpan<float> monoSamples, int sampleRate, long observedEndTimestamp)
    {
        if (sampleRate <= 0 || monoSamples.IsEmpty) return;
        double endTime = observedEndTimestamp * MillisecondsPerTick;
        double msPerSample = 1000.0 / sampleRate;
        lock (gate)
        {
            double gap = endTime - monoSamples.Length * msPerSample - lastInputTime;
            if (this.sampleRate != sampleRate || gap > 900 || gap < -900)
            {
                ResetState();
                this.sampleRate = sampleRate;
                windowSamples = Math.Max(1, sampleRate * WindowMs / 1000);
                lowCoefficient = Pole(170, sampleRate);
                dcCoefficient = Pole(30, sampleRate);
            }
            else if (Math.Abs(gap) > 120)
            {
                ResetWindows();
            }
            lastInputTime = endTime;

            for (int i = 0; i < monoSamples.Length; i++)
            {
                float sample = float.IsFinite(monoSamples[i]) ? monoSamples[i] : 0f;
                low += lowCoefficient * (sample - low);
                dc += dcCoefficient * (sample - dc);
                float bass = low - dc;
                float treble = sample - low;
                bassEnergy += bass * bass;
                trebleEnergy += treble * treble;
                if (++samplesInWindow == windowSamples)
                {
                    double time = endTime - (monoSamples.Length - i - 1 + windowSamples * 0.5) * msPerSample;
                    InspectWindow(time);
                    samplesInWindow = 0;
                    bassEnergy = trebleEnergy = 0;
                }
            }
        }
    }

    internal BeatTiming Read(long nowTimestamp)
    {
        double now = nowTimestamp * MillisecondsPerTick;
        lock (gate)
        {
            if (!IsFresh(now)) return default;
            double delay = (grid.Anchor - now) % grid.Period;
            if (delay < 0) delay += grid.Period;
            int period = (int)Math.Round(grid.Period);
            return new BeatTiming(true, period, Math.Clamp((int)Math.Round(delay), 0, period));
        }
    }

    internal void Reset()
    {
        lock (gate) ResetState();
    }

    private void ResetState()
    {
        sampleRate = 0;
        lastInputTime = 0;
        onsets.Clear();
        grid = default;
        ResetWindows();
    }

    private void ResetWindows()
    {
        samplesInWindow = 0;
        low = dc = 0;
        bassEnergy = trebleEnergy = bassPeak = 0;
        previousBass = previousTreble = 0;
        noveltyMean = noveltyDeviation = previousNovelty = earlierNovelty = previousThreshold = previousTime = 0;
    }

    private static float Pole(double frequency, int rate) => (float)(1 - Math.Exp(-2 * Math.PI * frequency / rate));

    private void InspectWindow(double time)
    {
        double bass = Math.Sqrt(bassEnergy / windowSamples);
        double treble = Math.Sqrt(trebleEnergy / windowSamples);
        double bassLevel = Math.Log(1 + bass / .002);
        double trebleLevel = Math.Log(1 + treble / .004);
        // Favor bass transients, while allowing percussion with little bass to establish a beat.
        bassPeak = Math.Max(bass, .99 * bassPeak);
        double novelty = bass + treble < .0025 || bass < .17 * bassPeak ? 0
            : .78 * Math.Max(0, bassLevel - previousBass) + .22 * Math.Max(0, trebleLevel - previousTreble);
        if (previousNovelty >= previousThreshold && previousNovelty > earlierNovelty && previousNovelty >= novelty)
            RecordOnset(previousTime, previousNovelty);

        earlierNovelty = previousNovelty;
        previousNovelty = novelty;
        previousThreshold = Math.Max(.11, noveltyMean + 1.8 * noveltyDeviation);
        previousTime = time;
        noveltyDeviation += .035 * (Math.Abs(novelty - noveltyMean) - noveltyDeviation);
        noveltyMean += .025 * (novelty - noveltyMean);
        previousBass = bassLevel;
        previousTreble = trebleLevel;
    }

    private bool IsFresh(double now) => grid.Period > 0 && now - grid.LatestBeat < Math.Max(1100, 2.35 * grid.Period);

    private void RecordOnset(double time, double strength)
    {
        if (onsets.Count != 0 && time - onsets[^1].Time < 105) return;
        while (onsets.Count != 0 && (onsets.Count >= MaximumOnsets || time - onsets[0].Time > HistoryMs))
            onsets.RemoveAt(0);
        onsets.Add(new Onset(time, Math.Min(strength, 3)));

        Grid candidate = InferGrid(time);
        if (candidate.Score < MinimumGridScore || candidate.Matches < 3)
        {
            if (IsFresh(time) && Math.Abs(PhaseError(time, grid.Anchor, grid.Period)) <= Tolerance(grid.Period))
                grid = grid with { LatestBeat = time };
            return;
        }

        if (!IsFresh(time))
        {
            grid = candidate;
            return;
        }
        double phaseError = PhaseError(candidate.Anchor, grid.Anchor, grid.Period);
        if (Math.Abs(candidate.Period - grid.Period) < .065 * grid.Period && Math.Abs(phaseError) < .13 * grid.Period)
        {
            grid = new Grid(candidate.Anchor - .72 * phaseError, .82 * grid.Period + .18 * candidate.Period,
                Math.Max(grid.LatestBeat, candidate.LatestBeat), candidate.Score, candidate.Matches);
        }
        else
        {
            Grid incumbent = ScoreGrid(grid.Anchor, grid.Period, time);
            if (candidate.LatestBeat >= incumbent.LatestBeat && candidate.Score >= incumbent.Score + .07)
                grid = candidate;
            else if (incumbent.LatestBeat > grid.LatestBeat)
                grid = grid with { LatestBeat = incumbent.LatestBeat };
        }
    }

    private Grid InferGrid(double time)
    {
        Grid best = default;
        // Use several recent anchors so an isolated offbeat cannot force the entire grid to follow it.
        int first = Math.Max(2, onsets.Count - 4);
        for (int i = onsets.Count - 1; i >= first; i--)
        {
            double anchor = onsets[i].Time;
            for (int j = i - 1; j >= 0; j--)
            {
                double distance = anchor - onsets[j].Time;
                for (int beats = 1; beats <= 4; beats++)
                {
                    double period = distance / beats;
                    if (period < MinimumPeriodMs) break;
                    if (period > MaximumPeriodMs) continue;
                    Grid fit = ScoreGrid(anchor, period, time);
                    if (fit.Score > best.Score) best = fit;
                }
            }
        }
        return best;
    }

    private Grid ScoreGrid(double anchor, double period, double now)
    {
        double tolerance = Tolerance(period);
        double total = 0, aligned = 0, latestBeat = double.NegativeInfinity;
        int matches = 0, first = 0, last = 0;
        foreach (Onset onset in onsets)
        {
            double weight = Math.Sqrt(onset.Strength) / (1 + (now - onset.Time) / 1400);
            total += weight;
            double offset = onset.Time - anchor;
            int slot = (int)Math.Round(offset / period);
            double error = Math.Abs(offset - slot * period);
            if (error > tolerance || (matches != 0 && slot == last)) continue;
            if (matches == 0) first = slot;
            matches++;
            last = slot;
            latestBeat = onset.Time;
            aligned += weight * (1 - .52 * error / tolerance);
        }
        if (matches < 3 || now - latestBeat > 1.35 * period) return default;
        double coverage = (double)matches / (last - first + 1);
        if (coverage < .6) return default;
        double score = aligned / total * (.38 + .62 * coverage);
        return new Grid(anchor, period, latestBeat, score, matches);
    }

    private static double Tolerance(double period) => Math.Clamp(period * .105, 25, 65);

    private static double PhaseError(double time, double anchor, double period)
    {
        double offset = time - anchor;
        return offset - Math.Round(offset / period) * period;
    }
}
