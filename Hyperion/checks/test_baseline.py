import contextlib, io, json, unittest
from baseline import analyze, stats

def fixture(n=100):
    return [dict(seq=i,case="clean",stock=24,camera="0",zoom=1,width=4080,height=3060,
                 jpeg=f"sample{i}.jpg",bytes=1000,rollMs=900 if i<60 else 1200,
                 intervalMs=3000,before={},after={}) for i in range(1,n+1)]

def run(rows,end="OPTICS_COMPLETE"):
    log="\n".join("INSTRUMENTATION_STATUS: stream=OPTICS "+json.dumps(r) for r in rows)
    with contextlib.redirect_stdout(io.StringIO()) as out:
        analyze(log+"\n"+end)
    return out.getvalue()

class Evidence(unittest.TestCase):
    def test_fixed(self):
        self.assertIn("+33.3%",run(fixture()))
        self.assertEqual(stats(list(range(1,31))),(15.5,29))
    def test_stopped(self):
        with self.assertRaises(ValueError): run(fixture(),"OPTICS_STOP cooldown")
    def test_corruption(self):
        for key,val in [('stock',1),('camera','6'),('seq',1),('zoom',2),('bytes',0),
                        ('jpeg','sample1.jpg'),('width',0),('case','lens-0')]:
            rows=fixture()
            rows[-1][key]=val
            with self.subTest(key=key), self.assertRaises(ValueError): run(rows)
    def test_sequences(self):
        for names in [['neutral','stack','lens-toggle-only','neutral-repeat'],
                      [f'lens-{i}' for i in range(10)]]:
            rows=fixture(len(names))
            for row,name in zip(rows,names):row['case']=name
            run(rows)
            with self.assertRaises(ValueError):run(rows[:-1])

if __name__=="__main__": unittest.main()
