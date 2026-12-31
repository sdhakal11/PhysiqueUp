# Neutral-purple base greys for the app's body art. The color ramp itself is computed in Palette.kt.
import pathlib
A=str(pathlib.Path(__file__).resolve().parent.parent/'app/src/main/assets/data')+'/'
for f in ('front','back'):
    s=open(A+f'body-{f}.svg').read()
    for a,b in {'#2B2E40':'#2E2B36','#363A50':'#3A3645','#3A3E54':'#3E3A49','#474C66':'#4C4759','#12101D':'#121016'}.items(): s=s.replace(a,b)
    open(A+f'body-{f}.svg','w').write(s)
