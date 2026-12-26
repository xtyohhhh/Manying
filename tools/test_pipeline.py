"""Run with python -B -m unittest discover -s tools from the repository root."""
from unittest import TestCase
import numpy as np
from arrange import agreement, make_keys, appearance_scores, group_voices
from voices import exclusive_intervals


class VoiceWindowTest(TestCase):
    @staticmethod
    def data(*windows):
        return [dict(start=start,end=end,kind=0) for start,end in windows]

    def test_mask_overlap_both_ways(self):
        lines=self.data((0,3800),(1100,4100))
        self.assertEqual({0:(0,1100)},exclusive_intervals(lines))

    def test_choose_longest_non_mixed_part(self):
        lines=self.data((0,7000),(1200,3100),(5400,6400))
        self.assertEqual({0:(3100,5400)},exclusive_intervals(lines))

    def test_boundaries_and_stage_notes(self):
        lines=self.data((0,590),(590,2000),(2000,2450))
        lines.append(dict(start=0,end=2500,kind=2))
        self.assertEqual({0:(0,590),1:(590,2000)},exclusive_intervals(lines))


class GeometryTest(TestCase):
    def test_missed_detection_silences_pointer(self):
        pts=[0,1,2,3,4,7,8,9,10,11,12]
        part=np.array([[t,.24,.42,.19,.21,.9,3.,1.,.95] for t in pts])
        keys=[]
        make_keys(part,0,700,np.arange(17)*42,0,42,keys)
        self.assertEqual([0,210,294,546],[k[0] for k in keys])
        self.assertEqual(1,len(keys[1]))
        self.assertTrue(keys[2][4])

    def test_never_refers_to_itself(self):
        scores=appearance_scores({'ids':np.array([1,2,3]),'features':np.ones((3,768))},
                {0:[(1,5.)],1:[(2,12.)]},[{'role':'x'},{'role':'x'}])
        self.assertNotIn('x',scores[1])
        self.assertIn('x',scores[3])

    def test_strong_mismatch(self):
        s={1:{'a':.41,'b':.93}}
        self.assertEqual(-1,agreement(s,1,'a'))
        self.assertEqual(1,agreement(s,1,'b'))
        self.assertEqual(0,agreement(s,2,'a'))

    def test_ambiguous_voice(self):
        self.assertEqual(({},{}),group_voices({'emb':np.zeros((2,256)),'indices':[0,1]},[]))
